# 阶段2 身体端口：进展记录

日期：2026-11-29  
状态：**进行中**——端口、任务基类、单元测试与实时停止验证已完成；GameTest 与「使用物品停止」尚未收口。  
对应计划：[development-plan.md](../development-plan.md) 阶段2、[阶段2 计划](./phase-2-plan.md)。

## 1. 已完成

### 1.1 统一身体端口

`com.strata.body`：

| 类 | 作用 |
| --- | --- |
| `BodyPort` | 唯一动作面：`move / lookAt / attack / dig / use / selectHotbar / stopAll / facts` |
| `MoveIntent` | 每 tick 的移动意图（前后左右/跳/潜行/疾跑），`IDLE` 表示停 |
| `BodyFacts` | 只读快照：位置、朝向、生命、饱食、选中槽、手持物、在用水/挖掘、按下的键 |
| `BodyAction` | 结构化结果：`DONE / PROGRESS / MISSED / DENIED / NEEDS_CONSENT / SERVER_REFUSED` |
| `PortLogic` | 平台无关的端口行为：每个入口先断言服务端主线程；`stopAll()` 先松键盘再松鼠标 |
| `PortBackend` / `NumenBodyBackend` / `NumenBodyPort` | Numen 适配层：移动/视角走 `Controls`/`Look`，破坏/放置/攻击/交互走 `Mouse`（自动过 Numen 权限层） |

### 1.2 任务基类与迁移

- `com.strata.task.StrataTask`：所有 Strata 任务的基类，`stop(...)` 统一调用 `port.stopAll()`（抢占/替换/身体消失三种原因都覆盖）。
- `com.strata.task.StrataTasks`：Strata 侧「当前任务」登记表，`/numen strata stop` 用它取消任务。
- `ProbeTask` 改为端口的使用者（`move`/`lookAt`/`stopAll`），不再直接触 `NumenPlayer.controls()/look()`。
- 新增 `DigProbeTask`：对一个方块持续挖掘，用于验证「停止后不残留挖掘状态」。
- 新增命令：`/numen strata probe long`、`stop`、`dig`、`facts`。

### 1.3 单元测试（11 项全过）

`./gradlew test`：`build/test-results/test/`

- `PortLogicTest`（5）：移动是替换而非累积、`stopAll` 顺序为「先键盘后鼠标」、`stopAll` 幂等、每个公共入口都先断言线程、非主线程调用在触身体前失败。
- `StrataTaskTest`（3）：`PREEMPTED`/`REPLACED`/`BODY_GONE` 三种停止都释放端口。
- `ProbeTaskTest`（3）：停止释放端口、`TIMEOUT`/`CANCELLED` 结果非空且信息完整。

## 2. 实时服务端验证

环境同阶段1：Numen 开发专用服务器 + `strata-0.1.0-dev.jar`，无头主人客户端。日志 `.build/p2-server.log`。

### 2.1 移动停止：键全部释放、位置停住

```
[10:16:09] command probe dispatched ... distance=200 target=201, -60, -7
[10:16:11] [strata] facts pos=9, -60, -7 keys=[FORWARD] digging=false usingItem=false
[10:16:13] command stop issued ... task=t2
[10:16:13] task_finished id=t2 task=strata.probe.walk status=stopped
           result=stopped by a /numen command — stopped before reaching 201, -60, -7
[10:16:15] [strata] facts pos=18, -60, -7 keys=[] digging=false usingItem=false
[10:16:17] [strata] facts pos=18, -60, -7 keys=[] digging=false usingItem=false
```

- 停止前按着 `FORWARD`；停止后 `keys=[]`。
- 停止后两次 `facts` 位置相同（18），证明没有残余移动。
- 结果消息带 `stopped by a /numen command` 前缀，说明 `TaskRecord.stop(COMMAND)` → `TaskResult.stoppedBy` 链路生效，任务没有被静默丢弃。

### 2.2 挖掘中途停止：挖掘状态清零

```
[10:17:32] command dig dispatched ... target=18, -63, -7
[10:17:32] [strata] facts pos=18, -62, -7 keys=[] digging=true ...
[10:17:32] command stop issued ... task=t5
[10:17:32] task_finished id=t5 task=strata.probe.dig status=stopped
           result=stopped by a /numen command — dig stop-probe cancelled after 8 ticks
[10:17:33] [strata] facts pos=18, -62, -7 keys=[] digging=false ...
[10:17:33] [strata] facts pos=18, -62, -7 keys=[] digging=false ...
```

- 停止前 `digging=true`（真实挖掘中），停止后立即 `digging=false`，没有残留挖掘。
- 同类任务的完成路径也验证过：`status=done result=broke 18, -61, -7 after 19 ticks`。

### 2.3 权限层（结构化拒绝）

挖掘自然方块在当前默认规则下被允许，所以本轮观察到的是成功路径；拒绝路径的映射由 `BodyAction` 的 `DENIED / NEEDS_CONSENT / SERVER_REFUSED` 三种状态承载，`NumenBodyBackend` 已把 `Mouse.Refusal.Denied/Asks/Server` 一一映射。**尚未在实时服上构造 deny/ask 规则**，留在下一轮与 GameTest 一起做。

## 3. GameTest 可行性调查（结论：当前工具链不可用）

本轮尝试把 Fabric GameTest 接进 Strata，结论是 **在 1.21.11 + 现有公开制品上跑不起来**，证据如下：

1. Minecraft 1.21.11 的官方 client/server/merged jar 里**没有** `net/minecraft/gametest/framework`（只有 `net/minecraft/gametest/Main`）。Loom 缓存、NeoForm 下载的原始 jar 都一致。
2. Fabric API 的 `fabric-gametest-api-v1:2.0.5+6fc22b9919` 仍按 intermediary 名引用 `class_4516`（GameTestHelper）和 `class_6302`（GameTest 注解）。`class_6302` 在 1.21.11 的 intermediary 映射里不存在，1.21.11 的 NeoForm 重编译产物里也没有 `GameTest` 注解类。
3. Numen 自己的测试没有走 Fabric 的注解扫描，而是用 `GameTestSuites` 经自建 `fabric-gametest` 入口注册套件，依赖 NeoForm 重编译出的 gametest 类；这条路对第三方插件不开放（`CompanionFactory`/`Companions` 是 `@Internal`，官方第三方样例也记录了「测试里无法拉起同伴」的缺口）。

尝试过的绕行：从 NFRT 重编译产物抽出 `net/minecraft/gametest/**` 作为本地 jar（162KB），加 `fabric-gametest` 入口、Loom `gameTestServer` 运行配置和 Numen 运行时 jar。编译阶段即失败于 `FabricGameTest`/`GameTest` 不存在，且该缺口在框架层而非配置层，故回退，不保留死代码。

**替代验证**（已执行，见第 2 节）：纯 JVM 单测覆盖端口停止逻辑 + 实时服务端脚本覆盖真实身体的停止行为。若后续要恢复 GameTest，需要先解决 1.21.11 的 gametest 类来源（例如 Numen/NeoForge 测试环境或降级基线），这属于工具链决策，已记录为待决。

## 4. 使用物品停止的实测结论

新增 `/numen strata use` 与 `/numen strata release`（直接调用 `BodyPort.use()` / `stopAll()`），用 RCON 给同伴发苹果和弓后实测：

```
[10:32:04] [strata] use DONE (used miss) usingItem=false        (弓)
[10:32:06] [strata] released keys=[] digging=false usingItem=false
```

结论：**`Mouse.use()` 是「点一下」，按下后立即松开**，所以 `usingItem` 在读 facts 时已经是 false——它不能表达「按住使用中」。因此实时服上无法用现有端口 API 构造「正在吃东西/拉弓时被停止」的状态；`stopAll()` 里 `Mouse.releaseAll()` 包含 `stopUse()`，其调用顺序由 `PortLogicTest` 覆盖。

**这暴露了阶段2 的一个真实缺口**：端口缺少「按住使用 / 按住挖掘」的持续动作语义（`use()` 瞬时、`dig()` 是持续但 `Mouse.digging()` 只在 tick 之间为真）。若阶段3 的战术动作需要「按住右键」或「吃食物」，端口应补 `useHold()`/`releaseUse()` 一对方法，并在 `stopAll()` 中释放。已记入下一轮。

## 5. 未完成

1. 按住类动作（`useHold`）与对应的停止证据（见第 4 节）。
2. **权限 deny/ask 的实时用例**：`NumenBodyBackend` 已把 `Mouse.Refusal.Denied/Asks/Server` 映射为 `BodyAction.DENIED/NEEDS_CONSENT/SERVER_REFUSED`；还需用 Numen 权限规则构造这两种裁决（可经 RCON 配规则）。
3. 库存状态断言（区分「正常拾取」与「停止残留」）。
4. 若坚持要实现 GameTest，需要先做第 3 节的工具链决策。

## 6. 下一轮

1~2 收口；第 3 节的工具链缺口作为待用户决策项上报。
