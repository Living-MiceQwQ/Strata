# 阶段2 身体端口：进展记录

日期：2026-11-29  
状态：**进行中**——端口、任务基类、单元测试与实时停止验证已完成；GameTest 受 1.21.11 工具链限制无法运行，权限 deny/ask 实时用例与库存断言尚未收口。  
对应计划：[development-plan.md](../development-plan.md) 阶段2、[阶段2 计划](./phase-2-plan.md)。

## 1. 已完成

### 1.1 统一身体端口（`com.strata.body`）

| 类 | 作用 |
| --- | --- |
| `BodyPort` | 唯一动作面：`move / lookAt / attack / dig / use / selectHotbar / stopAll / facts` |
| `MoveIntent` | 每 tick 移动意图，`IDLE` 表示停 |
| `BodyFacts` | 只读快照：位置、朝向、生命、饱食、选中槽、手持物、挖掘/使用状态、按下的键 |
| `BodyAction` | 结构化结果：`DONE / PROGRESS / MISSED / DENIED / NEEDS_CONSENT / SERVER_REFUSED` |
| `PortLogic` | 平台无关行为：入口先断言服务端主线程；`stopAll()` 先松键盘再松鼠标，幂等 |
| `NumenBodyBackend` / `NumenBodyPort` | Numen 适配：移动/视角走 `Controls`/`Look`；破坏/放置/攻击/交互走 `Mouse`（自动过权限层） |

### 1.2 任务层

- `StrataTask`：停止（`PREEMPTED/REPLACED/BODY_GONE`）统一调用 `port.stopAll()`。
- `StrataTasks`：Strata 侧当前任务登记表，供 `/numen strata stop` 取消。
- `ProbeTask` 改为端口使用者；新增 `DigProbeTask`。
- 命令：`probe long`、`stop`、`dig`、`use`、`release`、`facts`。

### 1.3 单元测试（11 项全过）

`./gradlew test`：

- `PortLogicTest`（5）：移动替换而非累积、`stopAll` 顺序、幂等、每个入口断言线程、非主线程在触身体前失败。
- `StrataTaskTest`（3）：三种停止原因都释放端口。
- `ProbeTaskTest`（3）：停止释放、`TIMEOUT/CANCELLED` 结果非空。

## 2. 实时服务端验证

环境：Numen 开发专用服务器 + `strata-0.1.0-dev.jar`，无头主人客户端；日志 `.build/p2-server.log`、`.build/p3-server.log`。

### 2.1 移动停止

```
[10:16:11] [strata] facts pos=9, -60, -7 keys=[FORWARD] digging=false usingItem=false
[10:16:13] command stop issued ... task=t2
[10:16:13] task_finished id=t2 status=stopped result=stopped by a /numen command — stopped before reaching 201, -60, -7
[10:16:15] [strata] facts pos=18, -60, -7 keys=[] digging=false usingItem=false
[10:16:17] [strata] facts pos=18, -60, -7 keys=[] digging=false usingItem=false
```

停止后键清空、位置冻结；结果带命令停止原因，未静默丢弃。

### 2.2 挖掘中途停止

```
[10:17:32] command dig dispatched ... target=18, -63, -7
[10:17:32] [strata] facts pos=18, -62, -7 keys=[] digging=true ...
[10:17:32] command stop issued ... task=t5
[10:17:32] task_finished id=t5 status=stopped result=... dig stop-probe cancelled after 8 ticks
[10:17:33] [strata] facts pos=18, -62, -7 keys=[] digging=false ...
```

停止后 `digging=false`，无残留挖掘。

### 2.3 使用物品：上游 API 边界（结论）

用 RCON 给同伴发苹果/弓后：

```
[10:32:04] [strata] use DONE (used miss) usingItem=false        (弓)
[10:32:06] [strata] released keys=[] digging=false usingItem=false
```

**原因**：Numen 的 `Mouse.use()` 是「点一下」——内部调用一次 `gameMode.useItem`，随即由服务端结束，不提供「按住右键」的持续入口，因此公共 API 下无法制造 `usingItem=true` 的持久状态。`stopAll()` → `releaseAll()` → `stopUse()` 对已处于使用中的状态仍然正确；若上游将来提供按住 API（或外部控制器直接进入使用态），该释放路径即可生效。这是上游 API 边界，不是 Strata 遗漏。

## 3. GameTest 可行性调查（结论：当前工具链不可用）

1. Minecraft 1.21.11 官方 client/server/merged jar 不含 `net/minecraft/gametest/framework`（只有 `net/minecraft/gametest/Main`）。
2. `fabric-gametest-api-v1:2.0.5+6fc22b9919` 仍引用 intermediary 的 `class_4516`/`class_6302`；`class_6302` 在 1.21.11 映射与 NeoForm 重编译产物中都不存在。
3. Numen 自身测试经自建 `GameTestSuites` + NeoForm 重编译类运行，不走 Fabric 注解扫描；第三方插件也没有测试期创建同伴的公共入口。

绕行尝试（从 NFRT 产物抽出 gametest 类、加 `fabric-gametest` 入口、Loom `gameTestServer`、Numen 作 `modLocalRuntime`）在编译阶段失败，已回退且不留死代码。

**替代验证**：纯 JVM 单测覆盖端口停止逻辑 + 实时服务端脚本覆盖真实身体停止行为（第 2 节）。

## 4. 未完成

1. 权限 deny/ask 的实时用例（RCON 配 Numen 权限规则，验证 `BodyAction.DENIED/NEEDS_CONSENT`）。
2. 库存状态断言（区分正常拾取与停止残留）。
3. GameTest：需要工具链决策（换基线或改用 Numen/NeoForge 测试环境）。
