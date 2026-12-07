---
status: accepted
---

# 由 VexBot 执行，Numen 承载 Agent 大脑

Numen 提供 LLM 循环、记忆、任务槽和唯一的 `NumenPlayer`。Strata 把模型选择的目标交给固定版 VexBot，并在 Numen 授予身体控制权的游戏刻调用原版控制器。直接运行 VexBot 的战斗循环，可以保留武器、走位、治疗和特殊战法之间的原有关联。 [构建锁定](../build-lock.md)

| 能力 | 执行入口 |
| --- | --- |
| 自卫与主动战斗 | 自卫反射沿用 VexBot 原版搜索范围、复仇和评分，并检查自卫条件与攻击权限。自动战斗会放开持续约 40 tick 无视线、无接近进展、无新伤害的目标。`strata.vex.attack` 接受 LLM 指定的目标。二者都调用 `SwordPvpController.tick()`，由 VexBot 按装备、设置和战况执行。 |
| 爆炸避险 | 普通苦力怕、高压苦力怕和已点燃的 TNT 共用一条反射。按各爆源的伤害范围和剩余引信选出撤离方向，再交给 VexBot 冲刺。盾牌有足够时间生效时面向爆源格挡，危险解除后把身体交还给原任务。 |
| 撤离与坠落 | `strata.vex.retreat` 使用 VexBot 拉开与近处威胁的距离。远距离或指定位置的撤离由 Numen 寻路。Numen 的紧急反射触发撤离与自救，并可由 VexBot 治疗、还击或用水桶自救。 |
| 行军和跟随 | `strata.vex.travel` 使用 VexBot 行军和障碍处理。精确站位、不定高度的坐标列、乘船和贴近掉落物由同一入口调度 Numen。`strata.vex.follow` 使用 VexBot 的玩家护卫、阵型和鞘翅跟随，并支持 Numen 的非玩家跟随。 |
| 巡逻、探索、开采 | `strata.vex.patrol` 使用 VexBot 已保存的路线。`strata.vex.wander` 选择区域内的探索点。`strata.vex.explore` 分段搜索指定方向。`strata.vex.mine` 对整块区域调用 VexBot，按方块筛选、限量挖掘和记录指定掉落物时复用 Numen。`strata.vex.harvest` 挖指定资源并拾取对应掉落物。 |
| 补给、闲时维护和自由对战 | `strata.vex.upkeep` 和 Numen 空闲时段运行 VexBot 原版维护流程。具备物资与战情条件时，由 VexBot 选择维修、战利品、潜影盒和末影箱补给。`strata.vex.skirmish` 是限时的单身体自由对战任务。 |
| 队伍 | 管理员可将自己的同伴加入已有的 VexBot 队伍。队伍配置交给原版 VexBot。队伍闲时指令在 Numen 任务槽空闲时执行。 |
| 通用任务与生命周期 | Numen 提供通用合成、建造、精细容器操作、重生和任务回执。原版 VexBot 独立假玩家的召唤、存档和练习对象由 VexBot 管理。 |

Numen 每刻按紧急反射、同步动作、当前任务、空闲行为的顺序分配身体。VexBot 按原版规则选择动作，Strata 接入 Numen 对攻击、挖掘、放置、交互、补给转移和丢弃的权限判定。权限拒绝会在任务回执里带上原因。战斗反射抢占时，Numen 保留原任务及其计时。交还时停止 VexBot 的持续输入和补给流程，原任务从当前战场继续执行。

战术后端 `strata.vex.tactics.enabled` 默认开启，PvP 由 `strata.vex.pvp.enabled` 单独开启。主动 PvP 任务和原版队伍指令仍受 Numen 的攻击权限约束。

上述替换在 Lua 函数登记、库导出和模型帮助同时生效。未支持的目标形式在派发任务前选择 Numen 执行，VexBot 的运行失败直接写入回执。自动自卫仍按原有反射顺序选择 Numen 兜底。

