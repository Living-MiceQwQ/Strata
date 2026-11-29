# 阶段2 身体端口：完成记录

日期：2026-11-29  
状态：**已完成**。GameTest 因 1.21.11 工具链不可用，按用户决定改用**真实服务器验收**，由 `tools/verify_phase2.py` 自动驱动并检查（12/12 项通过）。  
对应计划：[development-plan.md](../development-plan.md) 阶段2、[阶段2 计划](./phase-2-plan.md)。

## 1. 交付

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

`./gradlew test`：`PortLogicTest`（5，停止顺序/幂等/线程断言）、`StrataTaskTest`（3，三种停止原因释放端口）、`ProbeTaskTest`（3，结果非空与停止释放）。

## 2. 验收方式：真实服务器（替代 GameTest）

用户决定用真实服务器验证代替自动测试。脚本 [tools/verify_phase2.py](../tools/verify_phase2.py) 对运行中的 Numen 开发服务器做端到端检查：无头主人客户端发命令、RCON 查库存、解析服务器日志断言。运行方式：

```
# 先启动 Numen 开发服务器（加载 strata-0.1.0-dev.jar，RCON 25591）
python tools/verify_phase2.py --log .build/p4-server.log
```

12/12 通过：

```
PASS movement: body walked while the task ran        facts=[{'pos': '4, -60, -7', 'keys': '[FORWARD]', ...}]
PASS movement: stop reached the task                 command stop issued ... task=t8
PASS movement: task reported stopped (not dropped)   task_finished id=t8 task=strata.probe.walk status=stopped result=stopped by a /numen command — stopped before reaching 196, -60, -7
PASS movement: position frozen after stop            13, -60, -7 -> 13, -60, -7
PASS dig: task finished (done or stopped)            task_finished id=t9 ... status=stopped ... dig stop-probe cancelled after 8 ticks
PASS dig: stop path reported
PASS dig: no dig state left after stop               digging=false
PASS permission: deny makes the dig task fail        status=failed result=DENIED: denied by rule break(nature) (natural, nobody's)
PASS permission: denial is structured (DENIED)
PASS permission: ask makes the dig task fail         status=failed result=NEEDS_CONSENT: natural, nobody's: needs the owner's consent
PASS permission: consent request is structured (NEEDS_CONSENT)
PASS inventory: unrelated item count unchanged across stops
```

要点：

- 移动停止：停止前 `keys=[FORWARD]`；停止后键清空、两次 `facts` 位置相同。
- 挖掘中途停止：`digging=true` → 停止后 `digging=false`，任务 `status=stopped` 且带命令停止原因。
- 权限拒绝：主人加 `deny break(nature)` → 任务 `failed` 且结果以 `DENIED` 开头；加 `ask` → `NEEDS_CONSENT`。两条都来自 `Mouse.Refusal` 的结构化映射。
- 库存：与停止无关的物品数量在整轮验收前后一致。

### 2.1 使用物品的 API 边界

`Mouse.use()` 是「点一下」——调用一次 `gameMode.useItem` 后由服务端结束，**没有按住入口**，因此公共 API 下无法制造 `usingItem=true` 的持久状态来测「使用中停止」。`stopAll() → releaseAll() → stopUse()` 的释放路径本身正确，单测覆盖了调用顺序；若上游将来提供按住 API，该路径即可生效。

## 3. 为什么没有 Fabric GameTest

1. Minecraft 1.21.11 官方 client/server/merged jar 不含 `net/minecraft/gametest/framework`（只有 `gametest/Main`）。
2. `fabric-gametest-api-v1:2.0.5` 仍引用 intermediary 的 `class_4516`/`class_6302`，`class_6302` 在 1.21.11 映射与 NeoForm 重编译产物中都不存在。
3. Numen 自身测试经自建 `GameTestSuites` + NeoForm 重编译类运行，第三方插件无测试期创建同伴的公共入口。

绕行尝试（抽取 NFRT gametest 类、加 `fabric-gametest` 入口、Loom `gameTestServer`、Numen 作 `modLocalRuntime`）在编译阶段失败，已回退。经用户确认，本阶段以第 2 节的真实验收作为退出证据；若后续基线变化可再补 GameTest。

## 4. 遗留

- 若上游 `Mouse` 增加按住使用 API，补 `useHold/releaseUse` 与对应停止用例。
- GameTest 可等工具链支持后再补（不影响本阶段退出）。
