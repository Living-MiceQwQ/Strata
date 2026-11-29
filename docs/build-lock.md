# Strata 构建锁定记录

日期：2026-11-29  
状态：阶段1 进行中，本文随构建推进补齐校验值。

本文记录"到底用哪些版本的什么制品来构建 Strata"，使阶段1 的兼容性结论可复现。开发计划要求：Numen 与 VexBot 的 Beta、提交与发布制品关系必须写入构建记录，不能只依赖浮动版本号。

## 1. 基线

| 项 | 锁定值 | 说明 |
| --- | --- | --- |
| Minecraft Java Edition | `1.21.11` | ADR-0001；仍为混淆版本，需要 remap |
| Mod Loader | Fabric Loader `0.18.1` | 与 Numen 分支 gradle.properties 一致 |
| Fabric API | `0.139.5+1.21.11` | 同上 |
| Java | 21（Oracle JDK `21.0.4`，`C:\Program Files\Java\jdk-21`） | 编译与运行 |
| Gradle | `9.7.1`（wrapper） | 与本机缓存一致 |
| Loom | `net.fabricmc.fabric-loom-remap` `1.17.21` | 1.21.11 使用 obf+remap 变体 |

## 2. Numen

| 项 | 锁定值 |
| --- | --- |
| 仓库 | `https://github.com/Dwinovo/minecraft-numen.git` |
| 分支 | `1.21.11` |
| 提交 | `977ca0e5c1beaa5e83dc3409c22739e466b6dfec`（2026-11-11，`build(release): Paper 端暂不发布`） |
| 版本号 | `0.1.5`（gradle.properties） |
| 源码检出 | `C:\Users\buckx\Desktop\minecraft-numen-audit`（未改动源码） |
| 许可 | LGPL-3.0-only |

发布坐标（本地 maven，`Strata/.numen-maven`）：

| 制品 | 坐标 | 大小 | SHA-256 |
| --- | --- | --- | --- |
| Numen API（通用瘦 jar，Mojang 名） | `com.dwinovo.numen:numen-api-common-1.21.11:0.1.5:api` | 615,132 B | `CEBD5495431D9D17E8A460384A1D0787D168A8A40A928C1784A23CC1C361AD7B` |
| Numen API（Fabric 瘦 jar） | `com.dwinovo.numen:numen-api-fabric-1.21.11:0.1.5:api` | 613,368 B | `6D0038B7E117B0B086DC989F94316B33A7C06376D84DFE2304221C273A12A0C3` |
| Numen API（Fabric 完整） | `com.dwinovo.numen:numen-api-fabric-1.21.11:0.1.5` | 6,146,048 B | — |
| Numen 内容（Fabric，生产 remap，内含 numen_api JiJ） | `com.dwinovo.numen:numen-fabric-1.21.11:0.1.5` | 7,509,372 B | `68D96A8B5EB6EC0FE3515E4C4881F13BE5E8C6FF2D60CD6589CD66F0D0BDB958` |
| 纯 JVM 模块 | `numen-{store,ai,script,agent,permission,lua,mcp,ui}-1.21.11:0.1.5` | — | — |

Strata 发行制品：

| 制品 | 大小 | SHA-256 |
| --- | --- | --- |
| `strata-0.1.0.jar`（生产 remap，intermediary） | 18,960 B | `80EAF1382146D555376519828565ADDB668885AAC9471A22DB1E7FE741FF040D` |

发布命令：

```powershell
cd C:\Users\buckx\Desktop\minecraft-numen-audit
.\gradlew.bat :store:publish :ai:publish :script:publish :agent:publish :permission:publish `
  :lua:publish :mcp:publish :ui:publish :numen-api:common:publish :numen-api:fabric:publish `
  :numen:common:publish :numen:fabric:publish `
  -Plocal_maven_url=C:/Users/buckx/Desktop/Strata/.numen-maven `
  --init-script C:/Users/buckx/Desktop/Strata/tools/gradle/neoforged-mirror.init.gradle `
  --no-daemon --console=plain
```

### 网络绕行（只影响下载来源，不影响构建内容）

本机无法访问 `maven.neoforged.net`（DNS 污染 + TLS 重置）。构建通过本地只读中继取件：

1. `python tools/neoforged_proxy.py 8099` 在本机 `127.0.0.1:8099` 提供镜像，路径保持上游仓库前缀（`/releases`、`/mojang-meta`、`/snapshots`）。
2. 中继把请求转发到 `https://maven.neoforged.net`；本机直连被阻断时经 `https://cors.eu.org/` 代取，并写入 `tools/.proxy-cache/`。
3. `tools/gradle/neoforged-mirror.init.gradle` 把构建里所有 `maven.neoforged.net` 仓库改写到该中继。

追溯：NeoForm 运行时与 NeoForm 配置来自上游官方 maven，版本由 Numen 的 `gradle.properties` 固定（`neo_form_version=1.21.11-20251209.172050`、`moddev` 2.0.141 → NFRT 2.0.18）。中继只做转发，不修改字节。

## 3. VexBot

| 项 | 锁定值 |
| --- | --- |
| 版本 | `3.2.5+mc1.21.11`（Modrinth version id `jP9cCbJI`，Beta） |
| 文件 | `vexbot-3.2.5+mc1.21.11.jar`，4,072,097 字节 |
| SHA-1 | `8b7154e73fdd2e64e816fd16170f4b868fc8524e` |
| SHA-512 | `4e3c947af21f565b075edc05229b07180c234b43537207f1d82d129bb6bd7c8b8fb1b9c887234e374f331925c1d973ec17966096d6eeb2ef1ec542bcb0e4dab9` |
| 来源 | Modrinth API（`api.modrinth.com/v2/project/vexbot/version`） |
| 制品位置 | `Strata/.artifacts/vexbot/`（不入库） |

**许可风险（阶段3 前置）**：Modrinth 元数据为 `LicenseRef-All-Rights-Reserved`（monetized、无源码仓库），jar 内无许可正文，仅 `fabric.mod.json` 有 `"license":"MIT"` 字符串。因此当前**不满足"移植 MIT 代码"的证据要求**：在拿到作者书面授权/许可文件前，VexBot 只能作为黑盒基准，不能复制其字节码或反编译源码。详见 `docs/research/2026-11-29-vexbot-pin-audit.md`。

**Loader 版本冲突（阶段3/4 前置）**：VexBot 的 `fabric.mod.json` 声明 `fabricloader >= 0.19.3`，Numen 1.21.11 分支锁定 `0.18.1`。两者不能直接同服；阶段3 前需二选一：升级 Numen 的 loader 并回归，或把 VexBot 放到独立服务器作为黑盒基准。

**阶段1 处置**：遥测/扩展全程未启用——`vexbot_settings.json` 写 `{"global":{"statsOn":false},"teams":{}}`，JVM 加 `-Dvexbot.stats.url=`，不执行任何 `/vexbot extensions` 子命令。由于 loader 冲突，本阶段没有把 VexBot 真正装进 Numen 测试服（记录为已知缺口，见 `docs/progress/phase-1.md`）。

## 4. Strata 自身

| 项 | 值 |
| --- | --- |
| mod id | `strata` |
| 版本 | `0.1.0` |
| group | `com.strata` |
| 环境 | 服务端必需，客户端可选（阶段1 只用服务端） |
| 许可 | LGPL-3.0-only（阶段0 未单独拍板，先与 Numen 对齐；待用户确认） |

## 5. 阶段1 验证结果

- [x] 发布制品的 SHA-256 与文件大小（第 2 节）
- [x] 专用服务器实际加载日志：`[strata] initializing`、`[strata] Numen gate opened`、`[numen-task] scheduler heartbeat online`
- [x] 服务端验证结果：生成身体、任务完成（身体移动 2 格，`task_finished status=done`）、事件接收、MCP 接管（`halt EXTERNAL`）与交还（`run_started id=2` 恢复内脑）

完整证据与时间戳见 [阶段1 完成记录](./progress/phase-1.md)。
