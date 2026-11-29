# 阶段1 兼容性骨架：完成记录

日期：2026-11-29  
状态：**阶段1 退出条件已全部达成**，证据见第 3 节。  
对应计划：[development-plan.md](../development-plan.md) 阶段1。

## 1. 阶段目标（摘自计划）

> 建立 Fabric 1.21.11 工程，固定 Numen 源码提交和 VexBot 版本。验证同伴生成、同伴事件、身体公开动作端口、自定义工具、任务执行器、MCP 接管和交还。
>
> 退出条件：服务端可以稳定创建一个 Numen 身体，完成一次自定义任务，接收事件并在 MCP 交还后恢复内脑。VexBot 统计和扩展行为保持关闭。

## 2. 本轮交付

### 2.1 Strata 工程

- Gradle + `net.fabricmc.fabric-loom-remap 1.17.21`，MC 1.21.11 / Fabric Loader 0.18.1 / Fabric API 0.139.5+1.21.11 / Java 21。
- 只依赖 Numen 公开 API 的瘦 jar：`com.dwinovo.numen:numen-api-common-1.21.11:0.1.5:api`（编译期 `compileOnly`，运行期由 Numen 本体提供）。
- 源码（共 8 个类）：
  - `com.strata.StrataMod`：Fabric 入口，在 `onInitialize` 里 `NumenPlugins.register("strata", ...)`。
  - `com.strata.StrataPlugin`：唯一的登记块，注册任务执行器、5 个同伴事件、Lua API 组、事件类型和 `/numen strata` 命令。
  - `com.strata.probe.ProbeTaskRecord` / `ProbeTask`：自定义任务「向东走一小段」，用 Numen 身体端口（`controls()/look()`）执行。
  - `com.strata.api.StrataProbeApi`：Lua 组 `strata.probe.walk({distance=n})`，返回 `Job` 走 Numen 的任务槽。
  - `com.strata.event.StrataEvents`：SPAWN/REMOVE/DEATH/TASK_FINISHED/RUN_STARTED/RUN_ENDED 的只读观察与日志。
  - `com.strata.body.NumenBodies`：只用公开 API 的「主人 → 同伴 UUID」表，身体按 `NumenPlayer.findByUuid` 解析。
  - `com.strata.command.StrataCommands`：`/numen strata probe` 重跑一次探针任务。

### 2.2 固定版本 Numen 制品

从 `minecraft-numen-audit`（`1.21.11` @ `977ca0e5c1beaa5e83dc3409c22739e466b6dfec`，未改源码）构建并发布到 `Strata/.numen-maven`：

| 制品 | 大小 | SHA-256 |
| --- | --- | --- |
| `numen-api-common-1.21.11-0.1.5-api.jar` | 615,132 B | `CEBD5495431D9D17E8A460384A1D0787D168A8A40A928C1784A23CC1C361AD7B` |
| `numen-api-fabric-1.21.11-0.1.5-api.jar` | 613,368 B | `6D0038B7E117B0B086DC989F94316B33A7C06376D84DFE2304221C273A12A0C3` |
| `numen-fabric-1.21.11-0.1.5.jar`（发行/生产 remap，内含 `numen_api` Jar-in-Jar） | 7,509,372 B | `68D96A8B5EB6EC0FE3515E4C4881F13BE5E8C6FF2D60CD6589CD66F0D0BDB958` |
| `strata-0.1.0.jar`（生产 remap） | 18,960 B | `80EAF1382146D555376519828565ADDB668885AAC9471A22DB1E7FE741FF040D` |

网络绕行（`maven.neoforged.net` 在本机被 DNS 污染 + TLS 重置）：`tools/neoforged_proxy.py` 本地只读中继 + `tools/gradle/neoforged-mirror.init.gradle`，只影响下载来源，不修改任何字节。构建记录见 [build-lock.md](../build-lock.md)。

### 2.3 验证工具（可复跑）

- `tools/neoforged_proxy.py`：本地 maven 镜像（保留 `/releases`、`/mojang-meta` 路径；优先用本机 Gradle 缓存，缺失才经公共 CORS 中继取回，并派生校验和）。
- `tools/mc_owner_bot.js`：无头主人客户端（mineflayer 4.39，支持 1.21.11），把 stdin 转发为聊天/命令，并提取点击事件里的 MCP 明文令牌。
- `tools/owner_session.py`、`tools/attach_and_probe.py`、`tools/verify_phase1.py`：驱动、断言、日志取证。
- `tools/mcp_probe.py`：最小 MCP Streamable HTTP 客户端（initialize → tools/list → tools/call lua → DELETE）。
- `tools/mock_llm.py`：OpenAI Chat Completions 兼容的确定性桩模型（SSE 流），用于在没有真实 key 时验证内脑。
- `tools/seed_proxy_cache.py`：把本机 Gradle 缓存里的工具链制品灌进中继缓存。

## 3. 验证证据

运行环境：Numen 自带开发专用服务器（`numen/fabric/runs/server`，Fabric Loader 0.18.1），加载 Numen 本体 + `strata-0.1.0-dev.jar`，无客户端；主人由 mineflayer 机器人扮演。全程日志：`.build/numen-devserver5.log`。

### 3.1 插件装入与调度器

```
[09:57:58] (Strata) [strata] initializing; registering the Numen plugin namespace 'strata'
[09:57:58] (Strata) [strata] Numen gate opened; registering the Phase 1 capability surface
[09:58:02] (Minecraft) Done (0.630s)!
[09:58:03] (Numen) [numen-mcp] 远程端点已开启,http://127.0.0.1:8765/mcp
```

### 3.2 同伴生成 + 自定义任务执行（身体真的移动了）

```
[09:58:23] (Strata) [strata] companion_spawn name=StrataProbe uuid=039dc67b-… owner=StrataOwner at=-2, -60, -7
[09:58:23] (Strata) [strata] probe task dispatched target=1, -60, -7
[09:58:23] (Strata) [strata] task_finished id=t1 task=strata.probe.walk status=done
                              result=walked from -2, -60, -7 to 0, -60, -7 in 14 ticks
```

身体从 `x=-2` 走到 `x=0`（14 tick，约 0.7 秒），任务结果经 Numen 的任务槽以 `task_finished` 事件回到插件。另一次运行记录为 15 tick（`-8 → -6`）。

### 3.3 内脑运行（确定性桩模型）

```
[09:59:22] (Numen) [numen-entity#039dc67b-…] provider entry set to mock:mock
[09:59:22] (Numen) [numen-llm] client initialised: provider=mock, api=chat, model=mock-model,
                                  url=http://127.0.0.1:8899/v1/chat/completions, streaming=true
[09:59:22] (Strata) [strata] run_started id=1
[09:59:22] (Strata) [strata] run_ended id=1 outcome=DONE reason=
```

### 3.4 MCP 接管与交还

接管（外部大脑连着即接管，无握手）：

```
[10:00:07] (Numen) [numen-entity#039dc67b-…] halt EXTERNAL (phase=idle, abandoned calls=0, cleared queued=0, left=1)
[10:00:38] (Numen) [numen-program] 039dc67b-… runs ext-1 on the server (26 chars)
```

接管期间主人对同伴说话，内脑没有开新 run（符合预期，身体由外脑驱动）。外部大脑的 `tools/call`（`lua` + `numen.status.self()`）返回了身体的真实位置/背包/事件，说明工具确实落在同一具身体上。

交还（DELETE 会话）→ 主人再说话，内脑恢复：

```
[mcp] DELETE session (release)
[mcp] delete status=200
[10:00:53] (Numen) [numen-queue#039dc67b-…] 主动开轮:有急件(攒了 1 条/阈值 3,最老 0s/上限 180s,档位 3)
[10:00:53] (Strata) [strata] run_started id=2
[10:00:53] (Strata) [strata] run_ended id=2 outcome=DONE reason=
```

### 3.5 VexBot（统计与扩展保持关闭）

- 固定版本 `3.2.5+mc1.21.11` 已下载并校验（见 [build-lock.md](../build-lock.md) 与 [VexBot 审计](../research/2026-11-29-vexbot-pin-audit.md)）。
- 关闭方式已确认：`vexbot_settings.json` 的 `global.statsOn=false` + JVM `-Dvexbot.stats.url=`；不执行任何 `/vexbot extensions` 子命令。
- **兼容性发现（影响阶段3/4）**：VexBot 的 `fabric.mod.json` 要求 `fabricloader >= 0.19.3`，而 Numen 1.21.11 分支锁定 `0.18.1`。两者不能直接同服；阶段3 之前需要决定：升级 Numen 的 loader 并回归，或把 VexBot 放在独立服务器/第二身体作为黑盒基准。
- **许可发现（影响阶段3 的「移植」）**：公开元数据为 ARR、jar 内无许可正文；在没有作者书面授权/许可文件前，不能移植其代码。见 [VexBot 审计](../research/2026-11-29-vexbot-pin-audit.md) 与 [build-lock.md](../build-lock.md)。

### 3.6 权限层（抽查）

本阶段任务只做移动（`Controls`/`Look`），不触发 `Mouse` 的破/放/打，因此不涉及权限裁决。自定义任务走 `TaskDispatch`，抢占/恢复语义由 Numen 统一裁决；设计约束记录在 [Numen 插件契约](../research/2026-11-29-numen-plugin-contract.md)。

## 4. 结论与缺口

**达成**：服务端稳定创建 Numen 身体；Strata 自定义任务完成并回报；同伴事件被接收；MCP 接管使内脑让位、外脑驱动同一身体；断开会话后内脑恢复并完成新 run；VexBot 遥测/扩展全程未启用。

**未覆盖（不影响阶段1 退出）**：

1. 真实 LLM 提供商未接（用确定性桩模型验证内核链路）。接真 key 属于运行配置，不属于兼容性骨架。
2. 原版客户端未参与（主人用无头机器人）。界面/语音不属于阶段1。
3. VexBot 实际装载因 loader 版本要求未做（第 3.5 节），留待阶段3 决策。
4. 权限 `ask`/`deny` 分支、反射抢占、GameTest 断言属于阶段2/4。

## 5. 下一阶段入口

按计划进入阶段2「Numen 身体端口」：把移动、视角、攻击、使用物品、快捷栏、取消/抢占/恢复的语义收成 Strata 自己的 `BodyPort` 适配层，并用 GameTest/服务端用例证明停止后不残留按键、挖掘或使用状态。阶段3 之前先解决 VexBot 的 loader 与许可两个前置。
