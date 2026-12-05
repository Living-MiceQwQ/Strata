# 阶段3实服验收记录

日期：2026-12-02（Asia/Shanghai）
状态：**阶段3验收完成**

## 实服基线

本轮使用 Numen `1.21.11@977ca0e5c1beaa5e83dc3409c22739e466b6dfec` 的开发服务器，加载 Fabric Loader 0.19.3、Strata dev jar 和 VexBot 3.2.5+mc1.21.11。JVM 开关为 `-Dstrata.vex.tactics.enabled=true`。VexBot 仍作为同服行为基准，战斗动作由 Strata 的 `BodyPort` 送入唯一的 Numen 身体。

为避免旧世界遗留任务影响结果，本轮另用外部测试世界 `strata-phase3`。该世界只用于实服验收，不属于 Strata 仓库。

## 已通过

### 同体近战

在 `StrataProbe` 身上放入铁剑，在普通难度生成近身僵尸。日志先出现候选目标和接管，再出现成功交还：

```text
[04:44:33] [strata-vex] threat candidate=Zombie distance=2.0
[04:44:33] [strata-vex] engaging target=Zombie distance=2.0
[04:44:45] [strata-vex] combat released body state=SUCCESS
```

这条链使用 Numen 的同一身体完成移动、视角和攻击，目标死亡后释放端口。没有生成 VexBot `BotPlayer`。

### 权限拒绝与熔断

主人加入 `deny attack(hostile)` 后再次生成僵尸。动作拒绝保留了 Numen 权限层的原因，并进入 40 tick 熔断：

```text
[04:57:41] [strata-vex] threat candidate=Zombie distance=2.0
[04:57:41] [strata-vex] engaging target=Zombie distance=2.0
[04:57:41] [strata-vex] backend failed for 40 ticks: DENIED: denied by rule attack(hostile) (is hostile)
```

熔断期间战术链不重复抢占，Numen 原生反射可以接管身体。该场景验证了结构化 `DENIED` 到降级的路径。

### 目标半径边界

初版只用 `getBoundingBox().inflate(12)` 配合 `distanceToSqr`，实体包围盒会让中心距离超过 12 格的目标进入候选。当前实现增加 `body.distanceTo(mob) <= 12.0`，并由 [tools/verify_phase3.py](../../tools/verify_phase3.py) 拒绝日志中任何大于 12 格的接管距离。本轮日志中的边界接管距离均不超过 12 格，例如 11.99 格。

## 阶段边界

- 原有任务被战术反射抢占后恢复到完成的干净场景还没有形成稳定的自动断言。手工运行确认战斗结束后 Numen 继续获得身体，但需要独立测试世界和可解析的任务序列来作为退出证据。
- `ask attack(hostile)` 的 `NEEDS_CONSENT` 场景还没有单独纳入本阶段脚本。身体端口已经有该结构化状态，阶段2的 `break(nature)` 场景已证明映射路径。
- 逃跑链和 Vex 战斗链的唯一归属还没有完成成组存活率比较。当前注册顺序是逃跑链在前、Vex 链在中、原生 MobDefense 在后。
- 完整的盾牌、治疗、远程和 PvP 技巧在本阶段退出时仍属于后续切片，阶段5已经完成其首个同体响应实现。更高级的珍珠、水晶、Elytra 和移动技巧仍未纳入当前范围。

## 运行日志检查

```powershell
python tools/verify_phase3.py --log C:\Users\buckx\Desktop\minecraft-numen-audit\numen\fabric\runs\server\logs\latest.log
```

权限场景日志可以追加 `--require-denial --require-consent`，分别要求 `DENIED` 或 `NEEDS_CONSENT` 回执。阶段3 live driver 已完成任务恢复和 20 Agent tick 采样。能力归属和 Numen 与 Vex 的详细对照见 [能力对照与唯一控制器验证](./phase-3-capability-ownership.md)。
