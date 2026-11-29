# VexBot 3.2.5+mc1.21.11 固定版本取证与审计

- 审计日期：2026-11-29（Asia/Shanghai）
- 项目：Strata（`C:\Users\buckx\Desktop\Strata`）
- 对象：VexBot（Modrinth slug `vexbot`，project id `EPgNYyCG`），锁定版本 `3.2.5+mc1.21.11`
- 审计性质：只读取证。**未执行 jar，未启动游戏/服务器，未改动任何既有源码。**
- 写入范围：仅 `.artifacts\vexbot\` 与本文档。

## 0. 结论摘要（先看这里）

1. **版本已锁定并校验通过。** Fabric 构建 `3.2.5+mc1.21.11` 已下载到 `.artifacts\vexbot\vexbot-3.2.5+mc1.21.11.jar`，大小 4,072,097 字节，SHA-1/SHA-512 与 Modrinth API **完全一致**。
2. **许可证存在公开元数据冲突。** Modrinth 项目元数据是 `LicenseRef-All-Rights-Reserved`（且 `monetization_status = monetized`、`source_url = null`）；jar 内**没有任何 LICENSE/COPYING/NOTICE 文件**；全 jar 唯一的 MIT 声明是 `fabric.mod.json` 里一个 `"license":"MIT"` 字符串，没有许可正文、没有版权行。用户已提供作者澄清，项目决策按 MIT 推进选定算法的复用，同时保留该冲突并要求在正式发布前归档作者澄清或许可文件。
3. **遥测默认开启。** 设置键 `stats`（别名 `telemetry`、`livestats`），默认全局 ON；向 `https://api-mods.icondice.org/rest/v1/rpc/stats4_ingest` 每 200 tick 上报一次。关闭方式：`/vexbot settings stats off`、`vexbot_settings.json` 中 `global.statsOn=false`、或 JVM 参数 `-Dvexbot.stats.url=` 置空。
4. **扩展下载不是自动行为**，只在执行 `/vexbot extensions pull <id>` 等命令时联网；但 `config/vexbot-extensions.txt` **每次开服被重写**，且默认主机 `https://mods.icondice.org/vexbot-extensions` 在代码里始终追加，**没有配置项能移除它**（`-Dvexbot.extensions.url` 只能追加主机）。
5. **还有一个任务未提及、但开服即联网的行为：** `vexbot.access.PlayerBlocklist` 在 `onServerStarted` 立即 GET `https://mods.icondice.org/vexbot-extensions/vexbot-blocked.json`，之后每 36,000 tick（约 30 分钟）刷新，并写缓存 `config/vexbot-blocked.json`。**未找到关闭它的配置键或系统属性。**
6. 公开 API（`vexbot.api`）只有 3 个类、12 个静态方法，能力是「生成/移除机器人、套 kit、指定攻击/注视目标、查询」；**没有**暴露战斗策略或装备选择的编程接口。真正的战斗实现是 `vexbot.bot.ai.SwordPvpController` 等约 78 个顶层类组成的巨型状态机。

---

## 1. 版本锁定表

| 项目 | 值 |
|---|---|
| 项目名 / slug / id | VexBot / `vexbot` / `EPgNYyCG` |
| version_number | `3.2.5+mc1.21.11` |
| version id | `jP9cCbJI` |
| 文件名 | `vexbot-3.2.5+mc1.21.11.jar` |
| file id | `AN5Kwfhk` |
| 文件大小 | 4,072,097 字节（磁盘与 API 一致） |
| SHA-1 | `8b7154e73fdd2e64e816fd16170f4b868fc8524e` |
| SHA-512 | `4e3c947af21f565b075edc05229b07180c234b43537207f1d82d129bb6bd7c8b8fb1b9c887234e374f331925c1d973ec17966096d6eeb2ef1ec542bcb0e4dab9` |
| version_type | `beta` |
| status | `listed` |
| date_published | `2026-11-18T19:31:10.309037Z` |
| 下载时间（本机） | 2026-11-29 08:28:14 → 08:28:21 (+08:00) |
| loaders | `fabric` |
| game_versions | `1.21.11` |
| environment | `server_only` |
| dependencies | `[]`（无声明依赖） |
| 下载 URL | `https://cdn.modrinth.com/data/EPgNYyCG/versions/jP9cCbJI/vexbot-3.2.5%2Bmc1.21.11.jar` |
| 项目累计下载 | 358,188（本版本 9,790） |

校验命令与结果：

```powershell
Invoke-WebRequest -Uri $url -OutFile $out
Get-FileHash -Algorithm SHA1   $out   # 8b7154e7...524e   == API
Get-FileHash -Algorithm SHA512 $out   # 4e3c947a...dab9   == API
(Get-Item $out).Length                # 4072097           == API size
```

`version.json` 是 `https://api.modrinth.com/v2/version/jP9cCbJI` 的原始响应；另有 `project.json`、`versions-all.json`（107 个版本）、`download-record.json`（含下载时间戳）。

### 1.1 版本 changelog（原文摘录）

> VEXBOT 3.2.5 ON MODRINTH — MASSIVE SPEAR MACE IMPROVEMENTS / More Spear Dashing / Stun Slams 2-5 Tick (difficulty) / Much Better Spear Mace Logic / FIXED A GENRATIONAL BUG / Golden Apple Eating Would Not Work And Would Force Eat After 2s / Fixed /vexbot settings disconnection linked to the gui

注意：这是 **beta** 版本，且 changelog 自述修复了「设置界面导致断连」的问题；与 3.2.0（release）相比属于功能更新后的测试版。

---

## 2. 制品结构与元数据

- 条目总数：**638**；`.class` 文件：**575**。
- 顶层条目：`fabric.mod.json`、`vexbot.accesswidener`、`vexbot.mixins.json`、`vexbot.fakeplayer.mixins.json`、`vexbot.gauntlet.mixins.json`、`assets/vexbot/icon.png`、`META-INF/`、`vexbot/`。
- `META-INF/` 只有 `MANIFEST.MF` 和两个嵌套 jar：`jcodec-0.2.5.jar`（2,084,640 B）、`jcodec-javase-0.2.5.jar`（14,421 B）。嵌套 jar 内也**没有**许可文件。
- `MANIFEST.MF`：`Fabric-Jar-Type: classes`、`Fabric-Minecraft-Version: 1.21.11`、`Fabric-Loader-Version: 0.19.3`、`Fabric-Mapping-Namespace: intermediary`。

### 2.1 fabric.mod.json（全文要点）

| 字段 | 值 |
|---|---|
| `id` / `version` / `name` | `vexbot` / `3.2.5+mc1.21.11` / `VexBot` |
| `license` | **`MIT`**（仅此字符串，见第 3 节） |
| `environment` | `*`（客户端与服务端都可加载） |
| `accessWidener` | `vexbot.accesswidener` |
| `entrypoints.main` | `vexbot.VexBotFabric` |
| `entrypoints.client` | `vexbot.VexBotClient` |
| `mixins` | `vexbot.mixins.json`、`vexbot.fakeplayer.mixins.json`（`vexbot.gauntlet.mixins.json` 为 optional、mixins 为空数组，未被 fabric.mod.json 引用） |
| `depends` | `fabricloader >=0.19.3`、`minecraft ~1.21.11`、`java >=21`、`fabric-api *` |
| `jars` | `META-INF/jars/jcodec-0.2.5.jar`、`META-INF/jars/jcodec-javase-0.2.5.jar` |
| `authors` | `[]`（空） |
| `description` | “Server-side PvP training bot that fights using sword mechanics – w-tapping, strafing, and full-charge attacks. Players joining do not need VexBot on their client.” |

**观察（与 Modrinth 元数据不一致）：** Modrinth 写 `client_side: unsupported`、`environment: ["server_only"]`，但 jar 的 `environment` 是 `*` 且带 `client` entrypoint 与客户端 mixins（`SplashManagerMixin`、`ChatScreenMixin`、`GameRendererMixin` 等）。也就是说把 jar 放进客户端 `mods/` 也会被加载。Strata 只应放在服务端。

### 2.2 三个 mixin 配置

- `vexbot.mixins.json`：`required: true`，包 `vexbot.mixin`，16 个通用 mixin + 5 个 client mixin（`SplashManagerMixin`、`ChatScreenMixin`、`GameRendererMixin`、`GameRendererAccessor`、`MinecraftRenderTargetAccessor`）。
- `vexbot.fakeplayer.mixins.json`：`required: true`，`mixinextras >= 0.5.0`，包 `vexbot.fakeplayer.mixin`，39 个 mixin（玩家列表、连接、ChunkMap、追踪实体、爆炸、风弹等）。
- `vexbot.gauntlet.mixins.json`：`required: false`，包 `vexbot.mixin.gauntlet`，mixins 为空，未被引用。

`vexbot.accesswidener` 只有 4 行，均为 intermediary 名（`class_3898$class_3208`、`class_1657.method_7346`、`class_2168.field_9819`、`class_1918$class_11874`）。

---

## 3. 许可证据与冲突记录

### 3.1 证据表

| # | 证据位置 | 内容 | 性质 |
|---|---|---|---|
| 1 | Modrinth 项目 API `license` | `{"id":"LicenseRef-All-Rights-Reserved","name":"","url":null}` | 项目级声明：保留所有权利 |
| 2 | Modrinth 项目 API `monetization_status` | `monetized` | 该项目已开启变现 |
| 3 | Modrinth 项目 API `source_url` | `null` | 无源码仓库 |
| 4 | Modrinth 项目 API `issues_url` | `https://mods.icondice.org`（实为官网首页） | 无独立 issue tracker |
| 5 | jar 条目扫描（638 条） | **未找到** `LICENSE` / `COPYING` / `NOTICE` / `README` 任一条目 | 无许可正文 |
| 6 | `fabric.mod.json` | `"license":"MIT"`（单字符串，无版权行、无正文） | 唯一 MIT 声明 |
| 7 | 全部 575 个 class 的字符串扫描 | **未找到** `Copyright`、`All Rights Reserved`、`GPL`、`Apache` 等许可文本；除 fabric.mod.json 外无其他 `MIT` | 无附加声明 |
| 8 | 两个嵌套 jcodec jar | 内部同样**未找到**许可文件 | 第三方库许可文本缺失 |
| 9 | Modrinth 项目 body | 署名 “Made By Vortexal2, Gooob21 and Epic_ATK”，无仓库链接 | 作者保留权利 |

### 3.2 冲突判定

- `fabric.mod.json` 的 `MIT` 与 Modrinth 的 `LicenseRef-All-Rights-Reserved` **直接矛盾**。
- Modrinth 是分发与授权信息的权威登记处；项目同时标记 `monetized`、无 `source_url`、无许可正文，这三项都与「MIT 开源」不相容。jar 内也没有任何 MIT 正文可以佐证。
- 静态制品本身仍缺少完整 MIT 文本，正式发布前需要把作者澄清或许可文件作为可追溯证据归档。
- 对 Strata 的直接后果：
  - 可以按用户提供的作者澄清，以 MIT 方式复用选定的算法，并在 Strata 中保留作者与 MIT 声明；
  - VexBot 原 jar 不作为 Strata 的编译期依赖，也不直接随 Strata 再分发；
  - 仍应优先形成行为规格和窄接口移植，避免把巨型状态机整体内联进核心；
  - 如果后续作者澄清与公开声明发生冲突，暂停发布打包并重新核对许可证据。
- 记忆库里的既往结论（「闭源 ARR、无 1.21.1 构建」）与公开证据一致；本次同时记录用户提供的作者 MIT 澄清和 jar 内单字符串 MIT，两者仍需在发布前归档为正式证据。

**附带发现（安全，不是许可）：** `vexbot.stats.Stats` 的常量池里硬编码了一个 Supabase 的 `anon` 角色 JWT（`role: anon`，`iss: supabase`，`exp: 2040000000`），作为 `apikey` / `Authorization: Bearer` 头发送。这是客户端公开密钥，不是服务端密钥；但说明遥测端点可被任何拿到 jar 的人直接调用。本文不复述完整 token。

---

## 4. 遥测（telemetry）默认行为与关闭方式

实现类：`vexbot.stats.Stats`（`vexbot/stats/Stats.class`）。

### 4.1 开关与默认值（jar 内真实字符串/字节码）

| 项 | 值 | 证据 |
|---|---|---|
| 设置键 | `stats` | `SettingsCli` 静态表：`Kind.BOOL`，`ldc "stats"` |
| 别名 | `telemetry`、`livestats` | 同一处 `aastore` 的两个字符串 |
| 作用域 | 全局（默认列表，非 team 覆盖） | 描述文本末尾 “Global, ON by default” |
| 默认值 | **开** | `BotSettings.<clinit>`：`iconst_1; putstatic statsEnabled` |
| 运行期判断 | `BotSettings.statsEnabled && !ENDPOINT.isEmpty()` | `Stats.enabled()` |
| 描述原文 | “Anonymous usage stats for the public VexBot stats page (mods.icondice.org/vexbot/stats): bots online, kills, deaths, damage, blocks, armour, totems, teams, command and add-on names, the most-used bot names. Never player names, UUIDs, IPs, coordinates or chat. Global, ON by default” | 常量池 |

首次生效时日志会打印（原文）：

```
[VexBot] Anonymous usage stats are on (bot counts, kills, command names, popular bot names; never player names or IPs). Turn off: /vexbot settings stats off
```

### 4.2 上报端点与节奏

| 项 | 值 |
|---|---|
| 端点 | `https://api-mods.icondice.org/rest/v1/rpc/stats4_ingest` |
| 端点覆盖属性 | `vexbot.stats.url`（`System.getProperty`，默认即上面的 URL） |
| 上报周期 | 每 **200 tick** 检查一次（20 TPS 下约 10 秒） |
| 心跳 | `HEARTBEAT_MS = 25000`（25 秒，即使 bot 数没变也发） |
| 触发条件 | `dirty` 为真、或在线 bot 数与上次不同、或距上次上报 ≥ 25 秒 |
| 失败退避 | `PROBE_SECONDS = [30, 60, 120, 300, 600]`，失败后打印 “can't reach the stats server; pausing…” |
| 超时 | 请求 6 秒；关服收尾 2 秒 |
| 关服 | `Stats.stopping()` 会再发一次 `bots=0, stopping=true`（若已启用且曾上报过） |
| 服务器 tick 注册 | `VexBotCore.init()` 里 `Platform.onEndServerTick` 无条件注册 `Stats::tick` |

**关键点：** `Stats.tick` 在服务器启动后就开始跑，与「有没有机器人在线」无关；`post(server, 0)` 也会发送（用于把在线数归零/心跳）。

### 4.3 上报字段（常量名）

`bots_spawned`、`damage_dealt`、`bot_kills`、`kills_players`、`kills_mobs`、`kills_bots`、`bot_deaths`、`teams_created`、`blocks_placed`、`blocks_mined`、`armor_broken`、`armor_used`、`totems_popped`、`totems_forced`、`webs_placed`；外加 `installId`、`schema=4`、`peakBots`、命令名计数、扩展拉取计数、以及最多 `NAMES_SENT = 20` 个机器人名（本地最多记 `MAX_NAMES = 2000`）。作者声称不含玩家名/UUID/IP/坐标/聊天，**这一点只能按作者声明记录，本次未做网络抓包验证**（未运行 jar）。

### 4.4 三种关闭方式（按可靠性排序）

```text
方式 A（推荐，运行期+持久化）：
  /vexbot settings stats off
  # 等价写法：/vexbot settings telemetry off、/vexbot settings livestats off
  # 效果：BotSettings.statsEnabled=false，下一次保存写入 vexbot_settings.json

方式 B（离线预置，适合 Strata 阶段 1 的固定配置）：
  在服务器运行目录创建/修改 vexbot_settings.json：
  {
    "global": { "statsOn": false },
    "teams": {}
  }
  # 真实 JSON 键是 "statsOn"（SettingsPersistence.saveGlobal/loadGlobal），不是 statsEnabled
  # 顶层结构固定为 {"global":{...},"teams":{...}}

方式 C（兜底，JVM 级，连设置被误开也不发）：
  java -Dvexbot.stats.url= -jar server.jar
  # ENDPOINT 为空字符串 -> Stats.enabled() 恒为 false，不再 post，也不再探活
```

注意事项：

- 方式 B 的键名必须是 `statsOn`（已从字节码 `addProperty("statsOn", statsEnabled)` / `bool(obj,"statsOn",...)` 确认）。写成 `statsEnabled` 会被忽略，遥测仍为默认开。
- 文件损坏时 `SettingsPersistence` 会把原文件另存为 `*.corrupt-<时间戳>` 并用默认值继续（默认又是开），所以改完 JSON 要保证语法正确。
- 服务器正常关服时才会落盘；如果直接 kill，`statsOn=false` 可能没写进去，因此阶段 1 建议 **B + C 同时用**。
- 方式 A/B 只影响遥测；**不影响**第 6 节的阻止名单拉取。

---

## 5. 远程扩展下载（extensions）

实现类：`vexbot.extensions.ExtensionPuller`。

### 5.1 真实配置与常量

| 项 | 值 |
|---|---|
| 默认主机 | `https://mods.icondice.org/vexbot-extensions`（`DEFAULT_BASES` 唯一元素） |
| 清单路径 | 主机 + `/extensions.json`（`MANIFEST = "/extensions.json"`） |
| 主机列表文件 | `config/vexbot-extensions.txt`（`CONFIG_FILE`，相对服务器工作目录） |
| 主机覆盖属性 | `vexbot.extensions.url`（只**追加/前置**，不能删除默认主机） |
| 连接/请求超时 | 连接 10 秒、请求 20 秒 |
| 单文件上限 | `MAX_BYTES = 67108864`（64 MiB） |
| 校验 | 下载后校验 manifest 给出的 `sha256`，不匹配则拒绝 |
| 安装目录 | `<gameDir>/mods`（`FabricPlatform.extensionsDir()` = `FabricLoader.getGameDir().resolve("mods")`） |
| 平台限制 | 仅 Fabric/Paper（`supported()`），其他平台提示不支持 |
| 命令 | `/vexbot extensions pull <id>`、`list`、`update`、`unload` |
| ID 规则 | `[a-z0-9][a-z0-9-]{0,31}`（`SAFE_ID`） |

### 5.2 启动行为：只写配置，不下载

`VexBotCore.init()` 第一行调用 `ExtensionPuller.ensureConfig()`。它只做一件事：**每次开服重写** `config/vexbot-extensions.txt`，内容为：

```
# Where /vexbot extensions pulls add-ons from.
# One host per line, tried top to bottom until one answers.
# Plain http:// is allowed only for private/LAN/Tailscale addresses.
#
# THIS FILE IS REGENERATED EVERY SERVER START - edits here are lost.
# For a permanent custom host use: -Dvexbot.extensions.url=https://your.host
https://mods.icondice.org/vexbot-extensions
```

随后 `baseUrls()` 的顺序恒为：`-Dvexbot.extensions.url`（若非空）→ 配置文件中的非注释行 → **DEFAULT_BASES 永远追加**。因此：

- **未找到**任何配置键/属性可以移除默认扩展主机；
- **未找到**可以让 `ensureConfig` 跳过写文件的开关；
- 真正的网络请求只发生在执行 `pull/list/update/unload` 命令时（`resolveHost` 会 `hasInternet()` 探测 `https://cloudflare.com/cdn-cgi/trace`，再依次尝试主机）。

### 5.3 关闭方式

```text
1) 运行期：不要执行 /vexbot extensions pull|list|update|unload
   （list/update 也会先解析主机即联网，pull 会真正下载写盘）
2) 网络层：在主机防火墙/DNS 上屏蔽 mods.icondice.org（以及 api-mods.icondice.org，
   见第 6 节遥测/名单）；这会使扩展与名单功能降级，但不影响战斗本体
3) 审计：定期检查 <server>/mods/ 下是否出现非人工放置的 jar；
   扩展 jar 由本模组写入 mods/，文件名取自远端 manifest 并经 safeFileName 过滤
   （必须是不含 ".." 的 .jar 文件名），因此不能靠固定命名规则识别
4) 不要依赖修改 config/vexbot-extensions.txt：它每次启动都会被重写，
   且默认主机由代码追加，删掉也会回来
```

如果将来要做「指向本地 mock 主机」的受控实验，可以用 `-Dvexbot.extensions.url=http://127.0.0.1:<port>`（`allowedTransport` 允许私网/LAN/Tailscale 的明文 http）；但这只是改优先顺序，默认主机仍在列表末尾。

---

## 6. 其他远程行为（任务未点名，但同等重要）

### 6.1 阻止名单自动拉取（无开关）

实现类：`vexbot.access.PlayerBlocklist`。

| 项 | 值 |
|---|---|
| URL | `https://mods.icondice.org/vexbot-extensions/vexbot-blocked.json` |
| 触发 | `onServerStarted` 立即 `refreshAsync()`；随后 `tick()` 每 **36000 tick（约 30 分钟）** 刷新 |
| 缓存 | `config/vexbot-blocked.json`（HTTP 200 时把响应体原样写入；失败只 debug 日志 `[VexBot] block list not updated: {}`） |
| 用途 | 名单中的玩家/机器人不能执行 VexBot 命令（`refusal` 输出 “can't run VexBot commands.”） |
| 关闭开关 | **未找到**（无系统属性、无 config 键、无设置项） |

对 Strata 的含义：只要装了这个模组，开服就会有一次出站 GET；这是**默认行为，不可通过配置关闭**，只能靠网络层屏蔽或接受。屏蔽后功能退化为使用内置空集合 + 本地缓存。

### 6.2 其他出站

| 位置 | 目标 | 触发 |
|---|---|---|
| `vexbot.fakeplayer.bot.BotPlayer` | `https://sessionserver.mojang.com/session/minecraft/profile/` | 生成机器人时解析 UUID/皮肤（在线模式相关） |
| `vexbot.nick.SkinStorage` | `https://api.mineskin.org/generate/upload` | 使用自定义皮肤功能时上传 PNG（首次） |
| `vexbot.voice.PackHttp` | 常量池中只有 `http://` 前缀判断（语音包地址来源未在本次静态分析中定位到具体配置键） | 语音包下载（默认 `voiceLines=false`，即默认关闭） |
| `vexbot.extensions.ExtensionPuller` | `https://cloudflare.com/cdn-cgi/trace` | 扩展命令的联网探测 |

这些都是「用到才发」，与遥测/名单的「默认发」不同。

---

## 7. 公开 API 清单（`vexbot.api`）

`vexbot.api` 只有 3 个 class，全部是 `public final` + 静态方法，没有实例状态。方法签名（intermediary 名）与可读映射如下（`javap -p` 原始输出）：

| 类 | 方法（原始签名） | 可读说明 |
|---|---|---|
| `VexBotApi` | `static ItemStack[] decodeKitId(MinecraftServer, String)` | 把 kit ID 解码成物品数组（`class_1799` = ItemStack） |
| | `static boolean applyKitId(MinecraftServer, ServerPlayerEntity, String)` | 给玩家/机器人套用 kit（`class_3222` = ServerPlayerEntity） |
| | `static boolean spawnBot(MinecraftServer, String name, Vec3d pos, float yaw, String kitId)` | 生成机器人（`class_243` = Vec3d） |
| | `static boolean despawnBot(MinecraftServer, String)` | 移除机器人 |
| | `static void giveRandomGear(ServerPlayerEntity)` | 给随机装备 |
| | `static boolean hunt(String bot, String target)` | 让机器人追猎目标 |
| | `static void lookAt(String bot, String target)` | 让机器人注视目标 |
| | `static void clearLookAt(String bot)` | 取消注视 |
| | `static List<String> listBots()` | 列出机器人名 |
| | `static boolean isBot(MinecraftServer, String)` | 是否为本模组机器人 |
| | `static boolean isPracticeBot(String)` | 是否为练习假人 |
| | `static ServerPlayerEntity resolveBot(MinecraftServer, String)` | 名字 → 实体 |
| `VexBotEvents` | `static void registerDeathListener(PlayerDeathListener)` | 注册死亡回调 |
| | `static void fireDeath(ServerPlayerEntity, ServerPlayerEntity)` | 内部触发（public，但语义为内部） |
| `VexBotEvents.PlayerDeathListener` | `void onDeath(ServerPlayerEntity, ServerPlayerEntity)` | 回调接口 |

判断：这是**编排级 API**，不暴露战斗决策。想在 Strata 里「调用 VexBot 的战斗算法」没有官方入口；只能整模组安装后通过命令/事件观察，或（许可证不允许地）改字节码。

---

## 8. 内部战斗与装备类清单（仅名称与包）

> 只列包与顶层类名（内部类 `$...` 省略），供后续「行为规格」评估用。包路径均相对 `vexbot.`。

### 8.1 机器人实体与底层

| 包 | 顶层类 |
|---|---|
| `vexbot.fakeplayer.bot` | `BotPlayer`、`BotPathing`、`BotPlayerActionPack`、`BotCollisionSweep` |
| `vexbot.fakeplayer.bot.pathing` | 6 个顶层类（`PathFinder`、`PathSettings`、`Moves`、`MoveResult`、`MovementHelper`、`BlockProbe`），共 40 个 class（含内部类） |
| `vexbot.compat` | `CompatServerPlayer`、`McCompat` 等（BotPlayer 的父类所在包） |

`BotPlayer` 关键公开方法（节选）：

```java
public static int createFake(String, MinecraftServer, Vec3d, double, double,
                             RegistryKey<World>, GameMode, boolean);
public static BotPlayer respawnFake(MinecraftServer, ServerLevel, GameProfile, ...);
public void setMainHand(Hand);
public void botPlayerDisconnect(Text);
public void kill(Text);
public int shieldUpTicks();
public boolean stuckInBlock();
public CompletableFuture<Boolean> forceLoadSkin();
public void delayedExplosionKB(Vec3d);
public int delayTicks(int);
```

`BotPlayer` 有 90+ 个字段/方法，涵盖皮肤、UUID 批量解析、击退延迟、岩浆/窒息判定、盾牌计时等；它继承 `vexbot.compat.CompatServerPlayer`（跨版本兼容层）。

### 8.2 战斗状态机（`vexbot.bot.ai`，78 个顶层类）

完整顶层类名（按字母序）：

```
AnchorPvpController, ApproachStyle, ArmorEvaluator, ArmorManager, AxeController,
BoatTravelController, BotHide, BubbleWebController, BunnyHopController, CartController,
CartDoctrine, ChaseSpread, ChorusEscapeController, CobwebEscapeController,
CobwebTrapController, ComboBreakController, CpvpPracticeDummy, CrossbowChargeController,
CrossbowHelper, CrystalPvpController, CrystalSkill, DiveCover, DiveLead,
ElytraFollowController, ElytraMaceController, ElytraObstacleGuard, ElytraSkill,
ElytraSpearController, EnderPearlController, FightState, FireEscapeController,
FollowFormation, FormationAnchor, HeadWebController, HealingController, IdleHumanizer,
InvisibleSuitUp, ItemEvaluator, JumpPlaceController, LoadoutManager, LocalPlanner,
MaceController, MaceDiveForecast, MaceSmashGates, MaceTotemGuard, MendingController,
OffhandManager, OrbitalStrikeController, PathFollower, PearlAim, PearlCatchController,
PlacementRaycasts, PotionController, PredictionWebController, RangedController,
RestockController, RestockPlan, RiptideChaseController, RocketlessElytraController,
ScaffoldController, ShieldController, ShulkerRaidController, SpearMaceController,
SpreadOut, StrafeController, StunSlamDummy, SwapTechniques, SwingReach,
SwordPvpController, TridentMaceController, TunnelController, WanderController,
WaterBucketClutchController, WaterExit, WeaponSelector, WebDrainController,
WindBurstElytraController, WTapController
```

`SwordPvpController` 是总控：`javap -p` 输出 400+ 个成员，构造为 `SwordPvpController(ServerPlayerEntity, MinecraftServer)`，公开入口只有：

```java
public SwordPvpController(ServerPlayerEntity bot, MinecraftServer server);
public void tick();
public void shutdown();
public boolean isMendIntent();
public boolean isShieldBroken();
public boolean holdingStandoff();
public LivingEntity getTarget();
public ServerPlayerEntity getBot();
public String getRevengeTargetName();
public void notifyHurtBy(String);
```

它内部持有 50+ 个子控制器（`WTapController`、`StrafeController`、`ShieldController`、`HealingController`、`MaceController`、`SpearMaceController`、`ElytraMaceController`、`CrystalPvpController`、`AnchorPvpController`、`ComboBreakController`、`RestockController`、`ScaffoldController` …），私有方法约 200 个（`tickMeleeExchange`、`doCombo`、`doAutoCrit`、`doAxeFlick`、`tryJumpReset`、`startMaceDodge`、`pickCpvp` …）。

**评估：** 这是与 Minecraft 内部状态（tick、击退、盾牌冷却、网络延迟、属性修饰符）深度耦合的巨型状态机，不是可独立抽出的「战斗算法模块」。任何代码级移植都既不合法（见第 3 节）也不现实；可行的产出是把它当黑盒，记录「输入状态 → 可观察行为」的规格。

### 8.3 装备/武器选择

| 类 | 关键签名 | 作用 |
|---|---|---|
| `WeaponSelector` | `WeaponType selectWeapon(LivingEntity, double dist, boolean)`, `static WeaponType getType(ItemStack)`, `boolean selectCrossbowIfAvailable()`, `WeaponType currentType()` | 武器类型枚举 `SWORD/AXE/BOW/CROSSBOW/MACE/OTHER/EMPTY` |
| `ItemEvaluator` | `static double scoreWeapon(ItemStack)`, `scoreMace(ItemStack)`, `scoreShield(ItemStack)`, `isWeapon/isMace/isShield` | 武器/盾评分 |
| `ArmorEvaluator` | `static double score(ItemStack)`, `static EquipmentSlot getSlot(ItemStack)`, `isArmor` | 护甲评分与槽位判定 |
| `ArmorManager` | `void equipFromInventory()`, `boolean tickNavigation()`, `void resetNavigation()` | 穿甲、捡掉落、换最佳武器 |
| `OffhandManager` | `boolean tickTotem()`, `void tick()`, `boolean ensureShieldOffhand()`, `hasTotemInOffhand()`, `static boolean park(...)` | 副手图腾/盾管理 |
| `LoadoutManager` | `void tick()` | 保证背包里有盾、图腾、水桶、方块等固定物品 |
| `RandomGearGenerator` | `static void apply(ServerPlayerEntity)`, `rollFfaChestContents(...)`, `populateFfaChest(...)` | 随机装备生成（按 tier 权重） |
| `RandomGearConfig` | `boolean allow(String)`, `foodAllowed(String)`, `writeTo/readFrom(JsonObject)` | 随机装备类别开关 |
| `TechniqueConfig` | 30+ 个 boolean 字段（`wTap` 相关、`spearDash`、`stunSlam`、`pearlCatch`、`shieldDrain`、`elytraMace`、`rocketMace` …） | 技巧级开关（持久化在 `vexbot_settings.json` 的 `global`） |
| `DifficultyParams` | `missChance`、`accuracy`、`clutchAccuracy`、`reactionMinTicks/Max`、`shieldReactionMs`、`strafeAngle`、`critThreshold`、`stunSlamChance`、`reachFlips` … | 难度旋钮（`forPreset(Difficulty)`） |

### 8.4 其他相关包（规模参考）

`vexbot.bot` 共 141 个 class（含 `BotManager`、`BotPersistence`、`ai/`、`loadout/`、`perf/`）；`vexbot.fakeplayer` 110 个；`vexbot.gui` 44 个；`vexbot.team` 23 个；`vexbot.util` 35 个。

---

## 9. Strata 阶段 1：安装与关闭遥测/扩展的具体操作

> 目标：把 VexBot 作为「独立黑盒基准」装上，**关掉遥测**、**不触发扩展下载**，并把可避免的出站流量降到最低。全程不修改 VexBot jar，不把它放进 Strata 的构建依赖。

### 9.1 前置条件

| 项 | 要求 | 依据 |
|---|---|---|
| 服务端 | Fabric 1.21.11 专用服务器 | `fabric.mod.json` depends |
| Fabric Loader | `>= 0.19.3` | depends |
| Fabric API | 任意版本（`*`），需装 | depends |
| Java | `>= 21`（本机 `C:\Program Files\Java\jdk-21`） | depends |
| 客户端 | 不需要装（但 jar 的 `environment:"*"` 会被客户端加载，别放客户端） | 2.1 节 |

### 9.2 安装

```powershell
# 1) 校验（应输出 True/True）
$jar = 'C:\Users\buckx\Desktop\Strata\.artifacts\vexbot\vexbot-3.2.5+mc1.21.11.jar'
(Get-FileHash -Algorithm SHA1   $jar).Hash.ToLower() -eq '8b7154e73fdd2e64e816fd16170f4b868fc8524e'
(Get-FileHash -Algorithm SHA512 $jar).Hash.ToLower() -eq '4e3c947af21f565b075edc05229b07180c234b43537207f1d82d129bb6bd7c8b8fb1b9c887234e374f331925c1d973ec17966096d6eeb2ef1ec542bcb0e4dab9'

# 2) 放到服务端 mods/（不要放客户端）
Copy-Item $jar '<server>\mods\vexbot-3.2.5+mc1.21.11.jar'

# 3) 建议同时放 fabric-api 的 1.21.11 版本
```

### 9.3 第一次启动前就关遥测（推荐）

在服务端运行目录（与 `server.properties` 同级）创建 `vexbot_settings.json`：

```json
{
  "global": {
    "statsOn": false
  },
  "teams": {}
}
```

并在启动脚本的 JVM 参数里加兜底（注意等号后为空）：

```text
-Dvexbot.stats.url=
```

这样即使有人后来在游戏里把 `stats` 打开，`Stats.enabled()` 仍因 `ENDPOINT` 为空而恒 false。

若已经启动过一次，也可以直接改文件（先停服），把 `global.statsOn` 改为 `false`；或在控制台执行：

```text
/vexbot settings stats off
/vexbot settings list        # 确认 stats = off
```

### 9.4 启动后会出现的文件（用于核对，不是要改）

| 路径（相对服务端运行目录） | 何时出现 | 说明 |
|---|---|---|
| `mods/vexbot-3.2.5+mc1.21.11.jar` | 安装后 | 制品本体 |
| `config/vexbot-extensions.txt` | **每次开服重写** | 扩展主机列表；含默认主机行；改动会丢失 |
| `config/vexbot-blocked.json` | 首次成功拉取阻止名单后 | 名单缓存；无开关 |
| `vexbot_settings.json` | 首次保存设置/正常关服 | 顶层 `{"global":{...},"teams":{...}}`；遥测键 `statsOn` |
| `vexbot-pov/` | 使用 POV 录制时 | 录像输出 |
| `mods/<任意文件名>.jar` | 仅在执行 `/vexbot extensions pull` 后 | 扩展被直接写进 `mods/`，文件名来自远端 manifest，需人工审计 |

### 9.5 扩展：阶段 1 的硬规则

```text
1) 阶段 1 内禁止执行任何 /vexbot extensions 子命令：
   pull（下载写盘）、update（下载）、list（先解析主机即联网）、unload
2) 不要改 config/vexbot-extensions.txt 来“关掉”扩展：文件每次开服重写，
   且默认主机 https://mods.icondice.org/vexbot-extensions 由代码追加，删不掉
3) 需要网络层保证时：在服务器防火墙/DNS 上屏蔽
   mods.icondice.org 与 api-mods.icondice.org
4) 每次开服后检查 mods/ 是否多出非预期 jar；多出则停服删除并记录
```

### 9.6 阻止名单（不可关闭，需知情）

开服即 GET `https://mods.icondice.org/vexbot-extensions/vexbot-blocked.json`，之后约每 30 分钟一次，缓存在 `config/vexbot-blocked.json`。**未找到关闭开关**。若不希望这次出站：

- 在防火墙/DNS 层屏蔽 `mods.icondice.org`（功能降级为空名单 + 本地缓存，不影响主体）；
- 或接受这一次 GET，并在验收记录里注明「存在默认出站」。

### 9.7 验收检查清单

- [ ] SHA-1 / SHA-512 / 大小 与第 1 节一致；
- [ ] 服务端日志**没有** `[VexBot] Anonymous usage stats are on`（出现即说明遥测仍开）；
- [ ] `vexbot_settings.json` 中 `global.statsOn` 为 `false`；
- [ ] 进程网络连接中没有 `api-mods.icondice.org:443`（可用 `Get-NetTCPConnection -OwningProcess <pid>` 观察）；
- [ ] 未执行任何 `/vexbot extensions ...` 命令，`mods/` 无新 jar；
- [ ] 已记录开服时对 `mods.icondice.org` 的一次 GET（阻止名单），或已在网络层屏蔽；
- [ ] VexBot 只存在于 `mods/`，**没有**进入 Strata 的 `build.gradle` / `src/`。

---

## 10. 证据文件与未决项

### 10.1 本地产物（全部在 `.artifacts\vexbot\`）

| 文件 | 内容 |
|---|---|
| `version.json` | `GET /v2/version/jP9cCbJI` 原始响应（锁定版本） |
| `project.json` | `GET /v2/project/vexbot` 原始响应（许可/链接/变现状态） |
| `versions-all.json` | 该项目全部 107 个版本的原始响应 |
| `download-record.json` | 下载时间、校验值、来源 version id |
| `vexbot-3.2.5+mc1.21.11.jar` | 制品本体（未执行） |
| `jar-entries.txt` | `jar tf` 的 638 条条目 |
| `strings-all.csv` | 575 个 class 的可打印字符串（72,396 行） |
| `extracted/` | 解包内容（仅静态读取） |
| `javap/` | 关键类的 `javap -c/-p/-v` 输出 |

### 10.2 明确「未找到」的项（不要猜）

- **未找到** jar 内 LICENSE / COPYING / NOTICE / README 文件，也未找到任何 MIT 许可正文。
- **未找到** 关闭 `PlayerBlocklist` 远程刷新的配置键、系统属性或设置项。
- **未找到** 从扩展主机列表中移除默认主机 `https://mods.icondice.org/vexbot-extensions` 的配置方式（属性只能追加，配置文件每次重写）。
- **未找到** 遥测的独立配置文件；它只有 `stats` 设置项 + `statsOn` JSON 键 + `vexbot.stats.url` 属性。
- **未找到** `vexbot.api` 中任何战斗策略/装备选择的可编程接口。

### 10.3 未执行事项（合规声明）

- 未执行 jar（无 `java -jar`、无 `-cp` 加载）。
- 未启动 Minecraft 客户端或服务端。
- 未做动态抓包，因此遥测「不含玩家名/IP」只能按作者声明记录，未经运行验证。
- 未修改 `C:\Users\buckx\Desktop\Strata` 下除 `.artifacts\vexbot\` 与本文档以外的任何文件。

### 10.4 项目决策

VexBot 已固定版本并完成哈希校验，遥测与扩展保持关闭。根据用户提供的作者澄清，Strata 按 MIT 规划选定战斗算法的复用，保留作者与许可证声明。Modrinth ARR 元数据、jar 内缺少许可证正文和作者澄清之间的差异仍需在正式发布前归档。VexBot 原 jar 继续只作为同服基准与行为对照，不作为 Strata 的编译期依赖或再分发内容。
