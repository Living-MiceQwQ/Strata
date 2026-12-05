# 阶段5 生存纵向切片与 Vex 战术能力

日期：2026-12-05（Asia/Shanghai）
状态：**已完成**

## 目标

让一个 Numen 身体从脚本入口执行一条短生存链，覆盖采集、合成、导航、战斗、撤退和死亡恢复。战斗中的盾牌、治疗、远程和响应式 PvP 由 Strata 的 Vex 同体战术后端处理，身体仍由 Numen 调度器仲裁。

## 运行入口

Strata 将 `src/main/resources/numen/` 作为 Numen 内容包注册。服务器启动后可以用 `/numen drive` 运行生存模块。

```text
/numen drive <CompanionName> strata.survival.run({retreat_distance=8})
/numen drive <CompanionName> strata.survival.status()
```

实服验收需要让 Numen 权限规则允许身体采集自然方块，或者由主人处理 `numen.consent.ask`。Vex 战术后端通过 JVM 属性启用，PvP 还需要单独开关。

```text
-Dstrata.vex.tactics.enabled=true
-Dstrata.vex.pvp.enabled=true
```

Fabric 开发运行使用 `build/devlibs/strata-0.1.0-dev.jar`。发布到普通 Fabric 服务端时使用 `build/libs/strata-0.1.0.jar`。

`strata.survival.run` 的默认链路如下。

1. 扫描附近原木，走到目标并用 `numen.work.mine` 采集。
2. 用 `numen.inv.make` 合成木板、工作台、木棍和木镐。
3. 扫描石头，走到石头目标并采集，再合成石镐。
4. 如果发现威胁且设置了 `retreat_distance`，先记录 `RETREAT` 并远离目标。
5. 记录 `COMBAT`，调用 Numen 原生战斗入口。Vex 反射启用时，同一具身体上的 Vex 模式优先接管高频战斗输入。
6. 记录 `COMPLETE` 并返回采集数量、合成清单、战斗数量和撤退结果。

## 状态与死亡恢复

`SurvivalPlans` 以 Numen 身体的稳定 UUID 为键，将状态写入 Numen 配置目录下的 `strata-survival.properties`。

| 事件 | 状态变化 | 持久化内容 |
| --- | --- | --- |
| `strata.survival.begin()` | `IDLE` 到 `COLLECT` | 里程碑 |
| `strata.survival.mark(name)` | 记录当前里程碑 | 里程碑 |
| 身体死亡 | 进入 `DEATH_RECOVERY` | 死亡次数和死亡位置 |
| 身体重生 | 恢复到 `COLLECT` | `recovering=true` 只返回一次 |
| 生存链结束 | 进入 `COMPLETE` | 最终里程碑 |

重生回调会先恢复生存状态，再判断是否跳过兼容性启动探针。活动计划不会被探针移动，死亡后的任务槽也会先清理。

## Vex 同体能力

`VexCombatChain` 只注册一个 Numen 反射入口，`VexCombatTask` 通过 `BodyPort` 执行模式。

| 模式 | 触发条件 | 身体动作 | 完成条件 |
| --- | --- | --- | --- |
| `SHIELD` | 血量不高于 70%，目标是 Monster 或响应式 PvP 玩家，并且携带盾牌 | 切换副手、使用盾牌、保持短时格挡、释放使用 | 持盾计时到期或目标离开近距离 |
| `HEAL` | 血量不高于 45%，拥有食物或金苹果 | 持有物品并调用连续使用 | 生命值或饥饿值变化后重新选模式 |
| `RANGED` | 距离不低于 5 格，拥有弓或弩 | 持有武器、拉弓或装填、释放使用 | 达到弓或弩的拉弦计时 |
| `MELEE` | 其他战斗情况 | 接近、瞄准、攻击 | 目标死亡、离开范围或交给更高优先级反射 |

普通食物遵守原版规则，满饥饿时不会选作治疗物品。金苹果和附魔金苹果可以在满饥饿时触发治疗模式。PvP 默认关闭，开启后也只响应身体最近攻击者或已经伤害过身体的玩家，不主动攻击附近的无关玩家。

## 能力归属

| 能力 | 唯一主动控制器 | 交界 |
| --- | --- | --- |
| 采集和合成 | Numen Lua 原子动作 | Strata 只记录里程碑，不直接写世界或库存 |
| 非战斗导航 | Numen 移动和路径任务 | Vex 只有在战斗反射持有身体时写入战斗接近意图 |
| 战斗执行、盾牌、治疗、远程和响应式 PvP | Strata Vex 同体战术反射 | 所有动作经过 `BodyPort`，权限拒绝会熔断反射 |
| 逃跑、摔落、换气和脱困 | Numen 原生反射 | 注册顺序高于 Vex，Vex 释放身体后由 Numen 继续 |
| 死亡恢复 | Strata 生存状态与 Numen 生命周期 | 只保存 UUID、阶段、死亡计数和位置 |

完整矩阵见 [能力归属矩阵](../capability-ownership.md)。

## 验收证据

- `./gradlew test --no-daemon` 通过。战术策略单测覆盖普通食物满饥饿、金苹果满饥饿和远程距离门槛。
- 实服生存入口完成采集、合成、导航和状态链，返回结果包含木板、工作台、木棍、木镐和石镐。

实服成功回执如下，`status()` 返回 `COMPLETE`。

```text
ok · 54 calls · 22 s
crafted oak_planks=12, crafting_table=1, sticks=8, wooden_pickaxe=1, stone_pickaxe=1
dug=6, fights=0, retreat=false
status: deaths=0, last_death="", recovering=false, stage="COMPLETE"
```

- `2026-12-04-2.log.gz` 记录了死亡事件进入 `DEATH_RECOVERY` 并在重生时恢复到 `COLLECT`。
- `2026-12-05-2.log.gz` 记录了 `SHIELD` 进入和释放，以及弓的 `RANGED` 拉弦和释放。
- `2026-12-05-3.log.gz` 记录了 `PvPTarget` 被响应式目标筛选接管，并记录了同体 `SHIELD` 模式。
- `tools/verify_phase5.py` 可以对源码和外部 Numen 日志执行重复检查。

阶段5没有把 Vex 的珍珠、水晶、Elytra 和高级移动技巧加入首发切片。这些能力需要独立的动作端口和场景验收，留在阶段7的扩展范围。
