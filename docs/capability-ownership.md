# Strata 能力归属矩阵

状态：**阶段3验证完成，唯一主动控制器已冻结**

同一时间只有一个控制器可以主动驱动一项能力。Numen 负责身体调度、权限、任务槽和生命周期。Vex 战术后端只在 Numen 反射调度器授予身体控制权后运行。

| 能力 | Numen 能力 | Vex 行为基准 | 唯一主动控制器 | 边界与证据 |
| --- | --- | --- | --- | --- |
| 威胁筛选与战斗接管 | `FleeChain`、`MobDefenseChain` 提供原生威胁反射 | Vex 有高频目标选择、近战状态机和响应式 PvP 目标 | Strata Vex 同体战术反射 | Vex 链注册在 Flee 之后、MobDefense 之前，PvP 只在显式开关和伤害交换成立时加入 |
| 近战接近、瞄准和挥击 | Numen 提供 `AttackCompanionTask` 和 `Mouse` 动作 | Vex 提供剑战、冷却、追击和连击行为基准 | Strata Vex 同体战术任务 | 所有动作经过 `BodyPort`，不创建第二身体 |
| 远程攻击与 PvP 响应 | Numen 有基础战斗任务 | Vex 有弓、弩和 PvP 目标交换行为 | Strata Vex 同体战术后端 | 远程模式在距离门槛满足时拉弓或装填，PvP 只在启用开关且发生伤害交换时响应。实服日志见 [阶段5记录](./progress/phase-5-survival.md) |
| 盾牌格挡 | Numen 提供原版物品使用和身体动作端口 | Vex 有盾牌计时和受击响应行为 | Strata Vex 同体战术后端 | 低血量面对 Monster 或响应式 PvP 目标时持盾，释放仍走 `BodyPort.releaseUse()` |
| 治疗与进食 | Numen 提供食物状态和物品使用权限 | Vex 有治疗物品优先级 | Strata Vex 同体战术后端 | 金苹果可在满饥饿时使用，普通食物要求饥饿值低于 20，治疗动作完成后才重新选择模式 |
| 战斗目标优先级 | Numen 原生按危险和任务状态选择目标 | Vex 行为规格更强调近战目标和战斗交换 | Strata Vex 同体战术反射 | Monster 只选择 12 格内正在攻击身体或已锁定身体的目标，玩家还要满足 PvP 响应条件 |
| 战斗走位与接近移动 | Numen 导航负责长期路径 | Vex 行为基准负责战斗距离、追击和交换 | Strata Vex 同体战术任务 | 只在战斗任务持有身体时写入移动意图，非战斗导航被抢占 |
| 战斗退避与逃跑 | Numen `FleeChain` 已有血量、追击者和落点判据 | Vex 有战斗撤退和技巧状态，但尚未移植到 Strata 身体 | Numen `FleeChain` | Flee 注册顺序高于 Vex，Vex 失败后也让位给 Numen |
| 战斗装备选择 | Numen 负责库存和快捷栏语义 | Vex 提供武器、盾牌和治疗物品选择评分 | Strata Vex 同体战术后端 | Vex 只请求 `BodyPort.holdItem()`，库存写入和权限仍由 Numen 后端执行 |
| 摔落缓冲 | Numen `MLGChain` | Vex 有水桶和落地技巧基准 | Numen 原生反射 | Numen 的一刻级安全反射优先于战斗 |
| 换气与水下生存 | Numen `BreathChain` | Vex 有游泳和水下行为 | Numen 原生反射 | Vex 战斗任务不能绕过换气反射 |
| 脱困与卡住恢复 | Numen `UnstuckChain` | Vex 有障碍脱离和路径修正 | Numen 原生反射 | 由 Numen 统一释放移动控制并重新获得身体 |
| 非战斗导航 | Numen Pathing、`Trip` 和任务导航 | Vex 有 Bot 专属路径和跟随器 | Numen | Vex 战斗接近只在战斗任务期间生效 |
| 挖掘、采集、合成 | Numen 任务、权限和工具系统 | Vex 不是采集系统 | Numen | 战斗反射结束后原任务槽继续运行或返回结构化结果 |
| 建造与容器交互 | Numen 工具和身体端口 | Vex 不是长期建造和容器系统 | Numen | 通过同一 `BodyPort`，不由 Vex 直接改库存或世界 |
| 长期目标、任务编排和恢复 | Numen Agent Loop、任务槽和事件 | Vex 不承担长期规划 | Numen Agent Loop | LLM 不参与每 tick 战术决策 |
| 权限、停止、抢占和生命周期 | Numen 权限层、`TaskSelector` 和身体调度器 | Vex 行为只能作为被调度的策略 | Numen | `DENIED`、`NEEDS_CONSENT`、停止、死亡和身体移除都由 Numen 收口 |
| 记忆与 RAG | Numen 提供 Agent Loop 事件入口 | Vex 不提供 Strata 长期记忆 | Strata 记忆层 | 阶段5只记录生存里程碑，完整 RAG 计划在阶段6实现 |

## 验证规则

- Numen 负责身体控制权的唯一裁决。
- Vex 只通过 `BodyPort` 产生同体动作，不保存 `NumenPlayer` 或 VexBot `BotPlayer` 跨身体引用。
- 战斗执行与非战斗导航互斥，战斗反射释放后任务槽才能继续驱动身体。
- 逃跑、摔落、换气和脱困优先于 Vex 战斗。
- 未通过实服验收的 Vex 能力继续由 Numen 或明确的未实现状态负责，不能并行启用两个主动控制器。

对比依据见 [Numen 与 Vex 战术能力对照](./progress/phase-3-capability-ownership.md)。
