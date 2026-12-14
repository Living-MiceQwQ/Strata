# AgentLoop 事件保护与后续提案

2026-12-14 已接入事件队列保护。当前版本沿用原有系统提示词与模型上下文。下文的快照、提示词和按目标判断重复失败仍是提案。

## 当前实现

- 事件先经过 Numen 脚本监听器。等待中的脚本可以独占任务回执。其余事件进入同伴自己的队列，原始事件仍会经过本地日志和工具通知。Numen 日志里的 queued 表示收到输入，不能用它统计最终发送给模型的条数。
- 只对已识别的普通成功报告做本地计数，包括撤退成功、落地缓冲、自动自卫和游向空气。每个同伴最多保留 32 组，按任务、反射和目标分组。间隔达到 40 个游戏刻重新计数。缺少游戏时钟的外部输入按 2 秒估计。死亡、重生、切换维度、任务结束和控制边界会清理计数。未知反射保留。
- 同类失败在同一待投递区间内合并，紧急级别提高会产生独立事件。受伤合并保留最近来源与 min_hp。路况建议随关联任务结束清理。物资仍由原有检查器刷新。没有新增发送前的全量状态读取。
- 普通事件沿用默认 200 条容量。关键事件单独计算额度，包含主人输入、控制、死亡、重生、维度变化、权限、任务终态、脚本停止、紧急事件和仍需送达的反射。两类记录共享入队顺序。按原有控制指令边界分批读取，必要时扩展到首个唤醒事件，保持目标续跑语义。渲染继续使用 Numen 原有的主人消息置后规则。
- 待处理记录持久化到原有 inbox.jsonl。关键正文超过驻留额度时追加到临时文件，内存保留索引。持久日志始终保存完整正文，重启不依赖临时文件。持久化或临时存储写入出错时保留内存记录、报告故障并暂停新工具动作，停止指令不经工具执行。持久化恢复或积压下降后解除对应限制。
- 送出但未确认的关键事件在日志中使用 strata_pending/ 类型前缀。模型有效答复写入会话后确认。失败重试沿用已有用户消息，重启时依据事件 ID 和上条用户消息核对。主人停止、死亡或移除会结束被打断的旧批次。已完成工具调用仅在同一会话链内按调用 ID、工具名和参数一致时复用结果。新用户输入会隔离旧调用。
- 保护范围不含服务端进程在工具产生副作用与回执落盘之间崩溃的窗口。Numen 的聊天日志与收件箱分别异步写入，无法保证跨文件原子提交。大量关键事件积压时，索引和完整日志重写仍有开销。

### 回退与排查

两个 JVM 参数均默认开启，修改后重启。使用 `-Dstrata.inbox.aggregate=false` 停止普通反射聚合及提示合并。使用 `-Dstrata.inbox.protect=false` 关闭关键事件独立额度、未确认批次保护和工具回执复用。仍会读取之前留下的待确认记录。

测试入口见 [InboxGuardTest](../src/test/java/com/strata/agent/InboxGuardTest.java)。在不连接外部模型的测试服中，2,000 条成功撤退报告、1 条紧急换气告警和 1 条装备缺失报告均被监听器观察到，模型队列新增 2 条，溢出计数为 0。容量 4 下连续 15 条主人指令按序分批交付。模拟网络失败重试未重复注入输入，相同工具调用只执行一次。

## 为什么保留部分反射反馈

12 月 12 日客户端测试中，按相邻两次模型轮次之间的 queued 记录分组，共有 335 个轮次标记、2,953 条普通反射入队，未见紧急反射。按容量 200 推算，三个高峰窗口至少挤掉 2,153 条队列记录。此处是日志推算，不代表已知被挤掉的具体消息。

| 下一次模型轮次 | 入队 | 其中反射 | 超出容量 |
| --- | ---: | ---: | ---: |
| 14:26:24 | 312 | 311 | 112 |
| 14:41:42 | 1,877 | 1,860 | 1,677 |
| 15:17:33 | 564 | 546 | 364 |

Runner 的 chat.jsonl 前 851 行中，1,501 个事件有 804 个反射，占事件文本 114,005 / 237,384 字符。其中撤退 764 次、换气 22 次、落地水 9 次、装备替换 5 次、自卫 4 次。压力主要来自撤退。直接删掉普通反射后，这份日志按同样分组的峰值只剩 23 条，但也会删掉 16:35:49 弓损坏且没有替代品的反馈。仅改提示词无法防止入队时丢信息。

## 原始链路和改动位置

1. NumenReflexes.report 和 alert 同属 REFLEX。普通报告以 NOTICE 送达，紧急告警可以转为 STEER。NumenEvents.emit 先通知监听者。ServerPrograms.watch 可能消费正在等待的任务完成回执，Program.arrived 还会处理紧急中断。脚本暂停后，底层任务仍可能在运行。
2. NumenEvents.deliver 进入 AgentLoop.push，EventQueue.push 写入队列及日志，同时有工具通知。队列满时优先淘汰最老的非唤醒、非控制事件，找不到候选时仍可能淘汰最早项。普通通知即使不主动唤醒模型也占容量。保留原有唤醒等级、条数和等待时间判定。
3. AgentLoop.callModel 在压缩历史后通过 takeForCall 和 inject 注入事件。现有 ModelContext.project 处理出站副本，无法追回已淘汰的事件。建议在监听者处理结束、给模型入队之前分类。保留完整本地诊断和脚本订阅，不在 emit 总入口丢事件。

## 原设计与后续投递规则

| 事件 | 存放方式 | 唤醒与清除 |
| --- | --- | --- |
| 主人指令、停止、权限、死亡、重生、维度切换、任务终态 | 独立有序通道，按事件 ID 去重，保留任务 ID 和序号 | 沿用原语义。模型请求成功后确认消费。等待中的 Lua 回执只交付一次 |
| 仍在发生且需要改计划的危险、反射失败、关键装备损坏无替代 | 同一原因只保留首次、变化和解除，保留原始紧急级别 | 紧急项立即通知，未处理时持续出现在状态摘要。解除后移除陈旧告警 |
| 已自动处理的逃跑、换气、自卫、落地水、成功自动换装 | 每个同伴最多 32 个聚合槽，记录起止 tick、次数和最近结果 | 不唤醒，不抢占脚本。下一次正常调用只显示影响当前任务的变化，无影响则仅写本地日志 |
| 物资、路况、受伤统计 | 按类型和任务覆盖旧快照，频繁受伤合并最低血量与最近来源 | 提交前重读库存、位置和任务，清除已补齐物资和离开路段的建议 |

聚合键使用同伴、生命序号、维度、任务 ID、反射类型及目标或原因，不用坐标小数、时间或完整自然语言。优先由报告源提供类型和结果。未知报告初期原样保留。普通重复事件连续 40 tick 没有更新就结束本次聚合。切换世界、重生、取消任务立即关闭旧槽。危害升级不等待窗口结束。

关键通道与普通队列分开。内存达到上限时把关键记录按序号追加到本地持久日志，只在内存保留待取范围。磁盘写入失败要告警并对新任务施加背压，停止命令仍能直达执行器。每次取固定序号上界，按时间顺序分批交付，调用超时保留未确认批次，新到事件留给下一批。对已执行的工具调用用调用 ID 防重。禁止在 assistant 的 tool_calls 和对应 tool 结果之间插入任何事件。压缩历史时保留未完成调用对、当前目标与最后一次有效终态。

## 后续提案 · 模型每次应看到什么

建议在合法的消息边界附一份由运行时生成的快照。下面是拟议格式示例，字段不是当前 API。缺失信息标为 unknown，不由模型猜测。

~~~json
{"objective":"reach the stronghold","dimension":"overworld","program":"paused","task":{"id":"t42","action":"walk","state":"running","progress":"advancing"},"reflex":{"active":"none","resolved":["flee x7"]},"decision_needed":[]}
~~~

放入 NumenSystemPromptMixin 的英文增量建议如下。动态状态单独注入，不反复拼入系统提示词。

> Continue the owner's latest valid objective. Check the current dimension, active task ID, progress and unresolved interruptions before acting. A paused program can still have a running task. Never start a duplicate walk or attack while that task is running. Let automatic defense, air recovery and pickup finish. Treat resolved reflexes as history. Recheck current inventory before restocking. Use strata.needs for persistent pickup goals. Issue one strata.vex.attack for the selected target. Attack an end crystal only when explicitly requested. For a verified supply gap, obtain only the missing quantities and retry when inventory changes. For an incomplete search, seek additional terrain or let a segment finish. For an unreachable destination, choose a different approach. After repeated identical failures, explain the blocker and change the plan. Never claim arrival, pickup or a kill from an intent alone.

同一维度、目标、失败原因和库存连续两次不变时阻止第三次相同重试，改选观察点或报告阻碍。一次搜索未完不能推断缺料。死亡后关闭旧任务，保留死亡和复活顺序，不自动复盘或自动重发旧任务。主人新指令优先于旧目标。停用聚合时不影响原有任务生命周期。

## 验证和上线顺序

1. 先影子统计，不改投递。回放三个高峰窗口，分别记录原始数、合并数、队列峰值、丢弃的事件 ID、模型输入字符数和从告警到模型请求的延迟。
2. 仅启用已解决反射合并。模拟 2,000 次撤退中夹入主人停止、权限询问、死亡、复活、任务失败和弓损坏。要求关键事件零丢失、顺序不变、脚本订阅数不变，普通撤退不增加模型调用。
3. 再启用快照和提示词。覆盖请求超时、重启恢复、压缩期间来新指令、换维度、暂停脚本但任务运行、工具回执乱序。验证无重复动作、无孤立工具结果、无过期补给建议。
4. 分开控制聚合、关键通道、快照和提示词开关。先在测试同伴上比较重复调用次数和关键告警延迟。发现关键事件丢失、任务重复执行或工具配对错误，立即回退对应开关并保留诊断。
