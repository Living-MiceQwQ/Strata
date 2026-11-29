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

## 3. 未完成与阻塞

1. **GameTest 受阻（上游 API 缺口）**：Numen 的公共 API 没有「在测试里拉起一个同伴」的入口——`CompanionFactory`、`Companions` 均标 `@Internal` 且被排除在瘦 API jar 外；官方第三方样例也明确记录了同一缺口。可行路径（下一轮）：
   - 在 **测试源码集** 里用反射调用 `CompanionFactory.spawn/Companions.summon`（只影响测试，不进入生产 ABI，上游改动时测试会响亮失败）；
   - 建 `src/gametest` 源集 + 独立 gametest 模组 jar（`fabric-gametest` 入口），在 Numen 的 GameTest 运行里加载。
2. **使用物品停止**：`BodyPort.stopAll()` 走 `Mouse.releaseAll()`（含 `stopUse()`），单元测试覆盖调用顺序；实时服上还缺一个「正在使用物品」的场景（需要给同伴食物/药水，涉及额外世界操作，下一轮用测试夹具做）。
3. **库存状态断言**：完成挖掘会正常拾取掉落物（`main=minecraft:dirt`），这不是停止残留；GameTest 里应断言「停止本身不改变库存」。

## 4. 下一轮

按第 3 节 1~3 收口，然后写阶段2 完成记录并更新 [build-lock.md](../build-lock.md) 的验证清单。
