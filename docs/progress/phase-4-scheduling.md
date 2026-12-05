# 阶段4能力重叠与调度验证

日期：2026-12-03（Asia/Shanghai）
状态：**已完成**

## 退出条件

阶段4验证了战斗反射、当前任务、导航、采集、权限和生存反射之间的控制边界。阶段3 live driver 在全新 `strata-phase3-final` 世界中完成了战斗抢占、成功交还、原任务保留和 20 Agent tick 采样。

```text
PASS combat reflex preempted the long task
PASS combat reflex released the body
PASS the original long task remained resumable after combat
PASS 20-agent tick sample stayed within the 5 ms budget
[verify] 4/4 checks passed
```

阶段4审计入口是 [tools/verify_phase4.py](../../tools/verify_phase4.py)。

## 控制权边界

| 场景 | 主动控制器 | 验证结果 |
| --- | --- | --- |
| 僵尸或其他 Monster 接近 | Strata Vex 同体战术反射 | 近战接管、攻击、成功释放已通过 |
| 战斗期间的长期移动任务 | Numen 当前任务槽 | 原任务在 Vex 释放后仍可被停止并返回结果 |
| 权限拒绝和主人确认 | Numen 权限层 | `DENIED` 与 `NEEDS_CONSENT` 均保留结构化原因并熔断 |
| 逃跑和战斗退避 | Numen `FleeChain` | 注册顺序高于 Vex，Vex 失败后让位 |
| 摔落、换气和脱困 | Numen 原生反射 | Vex 注册顺序低于这些安全反射 |
| 非战斗导航 | Numen Pathing | Vex 只在战斗任务持有身体时写移动意图 |
| 挖掘、采集和合成 | Numen 任务系统 | Vex 没有采集和库存规划入口 |
| 记忆与 RAG | Strata 记忆层 | 反射不等待 LLM，也不写每 tick 记忆 |

## 源代码审计

- `VexCombatTask` 的移动、视角、攻击和释放全部通过 `BodyPort`。
- `VexCombatChain` 是唯一的 `BrainChains` 注册点，顺序为 29。
- `TacticalSettings` 默认关闭 Vex 后端，关闭时 Numen 原生反射链继续运行。
- Vex 代码没有 `BotPlayer` 身体引用，也没有第二个 tick 调度器。
- 目标筛选限制在 12 格内的 Monster，避免战斗链接管非战斗导航目标。

## 性能与后续边界

20 Agent 采样满足 5ms tick 增量门槛。首次 baseline 处于服务器预热阶段，loaded 样本低于 baseline，后续空闲采样约 1.3ms。阶段4只完成调度和归属验证，阶段5已经在同体端口上完成盾牌、治疗、远程和 PvP 响应切片。Vex 的珍珠、水晶、Elytra 和高级移动行为仍属于后续独立切片。
