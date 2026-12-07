---
status: accepted
---

# 由 VexBot 执行，Numen 承载 Agent 大脑

Numen 提供 LLM 循环、记忆、任务槽和唯一的 `NumenPlayer`。Strata 把模型选择的目标交给固定版 VexBot，并在 Numen 授予身体控制权的游戏刻调用原版控制器。直接运行 VexBot 的战斗循环，可以保留武器、走位、治疗和特殊战法之间的原有关联。 [构建锁定](../build-lock.md#3-vexbot)

| 能力 | 执行入口 |
| --- | --- |
| 自卫与主动战斗 | 自卫反射用 VexBot 原版复仇和评分挑选 12 格内的威胁。`strata.vex.attack` 接受 LLM 指定的目标。二者都调用 `SwordPvpController.tick()`，由 VexBot 按装备、设置和战况启用近战读招、弓弩、护盾、特殊武器、末影珍珠、药水和战中补给。 |
| 撤离与坠落 | Numen 的紧急反射负责触发。VexBot 执行治疗和近处拉开距离，Numen 路线负责拉开更长距离。撤离中的有条件还击使用 VexBot 的弓弩。坠落时优先调用 VexBot 的水桶自救。 |
| 行军和跟随 | `strata.vex.travel` 执行 VexBot 行军和障碍处理。`strata.vex.follow` 使用 VexBot 护卫、阵型和鞘翅跟随。 |
| 巡逻、探索、区域开采 | `strata.vex.patrol` 使用 VexBot 已保存的路线。`strata.vex.wander` 选择区域内的探索点。`strata.vex.mine` 调用 VexBot 的区域采矿和选工具。 |
| 补给、闲时维护和自由对战 | `strata.vex.upkeep` 和 Numen 空闲时段运行 VexBot 原版维护流程。具备物资与战情条件时，由 VexBot 选择维修、战利品、潜影盒和末影箱补给。`strata.vex.skirmish` 是限时的单身体自由对战任务。 |
| 队伍 | 管理员可将自己的同伴加入已有的 VexBot 队伍。队伍配置交给原版 VexBot。队伍闲时指令在 Numen 任务槽空闲时执行。 |
| 通用任务与生命周期 | Numen 提供资源簇采集、通用合成、建造、精细容器操作、重生和任务回执。原版 VexBot 独立假玩家的召唤、存档和练习对象由 VexBot 管理。 |

Numen 每刻按紧急反射、同步动作、当前任务、空闲行为的顺序分配身体。VexBot 按原版规则选择动作，Strata 接入 Numen 对攻击、挖掘、放置、交互、补给转移和丢弃的权限判定。权限拒绝会在任务回执里带上原因。战斗反射抢占时，Numen 保留原任务及其计时。交还时停止 VexBot 的持续输入和补给流程，原任务从当前战场继续执行。

战术后端 `strata.vex.tactics.enabled` 默认开启，PvP 由 `strata.vex.pvp.enabled` 单独开启。主动 PvP 任务和原版队伍指令仍受 Numen 的攻击权限约束。

