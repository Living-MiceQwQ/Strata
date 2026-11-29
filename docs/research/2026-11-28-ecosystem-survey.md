# Strata 生态调研

日期：2026-11-28  
状态：事实调研稿，产品取舍已记录，剩余内容为实现阶段验证项

## 调研结论摘要

- Numen 与 Strata 的核心设想最接近。它已经提供 Minecraft 内的 Agent Loop、服务端真实玩家身体、工具调用、Lua 技能、会话记忆、长期目标、自动压缩和外部 MCP 大脑接口。
- VexBot 的下层能力很强，尤其是服务端假玩家、PvP、寻路和高频战斗逻辑。用户已确认作者澄清其正确许可为 MIT，但公开页面仍有 ARR 元数据残留，且公开 API 与内部实现都在快速变化。它适合作为固定版本的算法来源和概念验证组件，不能把未锁定的内部 ABI 当作 Strata 核心契约。
- Baritone 是目前最成熟的开源执行器候选之一，提供跨 Fabric、Forge、NeoForge 的导航、挖掘、建造和公开 Java API。它主要面向客户端玩家控制，能否直接驱动 Numen 的服务端玩家身体需要单独做概念验证。
- Mineflayer 和 Voyager 对 Agent 设计、技能库、错误反馈和插件组织很有参考价值，但它们是外部 Node.js Bot 或研究框架，不能直接满足“最终交付为 Mod”的形态。
- 各参考项目存在共同版本的 Fabric 构建。当前较稳妥的首个集成基线是 Minecraft 1.21.11 + Fabric + Java 21。Numen 与 VexBot 都声明支持该组合，Baritone 也有对应构建。26.x 可以作为后续端口目标，首发不宜同时承担 Java 25、映射变化和模组生态迁移成本。

## Numen

### 已确认能力

Numen 是 LGPL-3.0 开源项目，当前仓库 README 声明支持 1.20.1 至 1.21.11 的多个 Fabric/NeoForge 构建，以及 26.1.2、26.2 的 Fabric/NeoForge 构建。项目本身已经以 Mod 形态发布。

Numen 的架构与 Strata 的目标高度重合。它把 Minecraft 中的服务端 `ServerPlayer` 作为身体，让红石、容器、怪物 AI 和其他模组沿用原版玩家代码路径。中间层通过工具契约和 Lua 原子动作连接大脑，覆盖感知、移动、挖掘、建造、战斗、容器和交互。工具结果回到对话，帮助模型根据真实反馈继续行动。

当前 API 文档还提供 `NumenTool`、`ToolRegistry`、`ToolCall`、`TaskResult`、`NumenGateway` 等公开接口。外部大脑可以通过 MCP 接管身体，内置大脑可以在本地调用模型。Numen 的 API 项目声明对话记忆跨存档持久化，并在上下文过长时自动压缩。它还提供 Markdown 技能系统和多加载器工程结构。

### 对 Strata 的直接启示

1. 优先把 Strata 设计成 Numen API 之上的能力层和编排层，先验证 API 是否覆盖需要的身体、事件、工具和接管语义。
2. 只有当 Numen 的 API 无法支持反射层、权限边界、记忆检索或任务调度时，才考虑 fork Numen 的具体模块。
3. Strata 的新增代码应集中在高层调度、记忆策略、反射层接口、能力发现和可观测性，而不是重复实现玩家身体和基础 Agent Loop。

来源：[Numen 主仓库](https://github.com/Dwinovo/minecraft-numen)、[Numen API 文档](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/numen-api/README_EN.md)、[Numen Agent Loop 设计](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/docs/agent-loop.md)

## VexBot

### 已确认能力

VexBot 的官方 Wiki 将它定义为服务端假玩家 Bot。Bot 使用玩家式的装备、护甲、击退、进食、格挡、暴击、末影珍珠和死亡流程，加入服务器的玩家不需要安装客户端模组。官方文档列出了目标选择、跟随、编队、地形避障、游泳、搭路、隧道、移动中放置方块、悬崖保护和大量 PvP 技巧。

VexBot 当前声明支持 Fabric 和 Paper 服务端，并覆盖 1.21.11、26.1.2、26.2、26.3 等版本。官方 Wiki 说明它暴露 `vexbot.api`，其他 Fabric 模组可以通过公开 API 驱动 Bot，扩展以独立模组形式安装。Modrinth 页面把许可标为 ARR。官方 Wiki 还说明默认发送匿名使用统计，管理员可关闭。

### 对 Strata 的直接启示

1. VexBot 可作为反射层的能力来源，尤其适合战斗、目标选择和服务端高频响应。
2. 需要先验证 VexBot API 是否能够接管一个由 Numen 创建的身体，或只能创建和驱动它自己的 Bot。若只能创建独立假玩家，两个身体之间会出现状态、库存和目标同步问题。
3. Strata 可以在保存作者澄清和许可文件后移植需要的 MIT 代码，但不应把 VexBot 的 BotPlayer、内部 AI 调度和专属 Mixin 当作核心运行时 ABI。VexBot jar 仍作为可选概念验证和基准组件。
4. 使用 VexBot 前需要记录许可元数据差异、API 版本、遥测开关和公共服务器部署影响，避免把未确认的外部行为写成核心契约。

来源：[VexBot 官方 Wiki：入门](https://mods.icondice.org/vexbot/wiki/getting-started)、[VexBot 官方 Wiki：扩展与 API](https://mods.icondice.org/vexbot/wiki/extensions)、[VexBot 官方 Wiki：战斗](https://mods.icondice.org/vexbot/wiki/combat)、[VexBot Modrinth 页面](https://modrinth.com/mod/vexbot)

## Baritone

Baritone 是 LGPL-3.0 开源的路径规划和自动化引擎。其仓库 README 列出 Fabric、Forge、NeoForge 的 1.21.1、1.21.3 至 1.21.11，以及 26.1 至 26.3 构建。公开 API 位于 `baritone.api`，文档列出了路径进程、挖掘、建造、跟随、探索和 Elytra 飞行等高层行为。

Baritone 是很好的确定性执行器候选，但它的典型集成点是客户端玩家。Numen 的身体是服务端 `ServerPlayer`，两者是否能共享一个 Agent 身体、是否需要一个服务端 Baritone 分支，以及在专用服务器上是否能保持稳定，需要通过最小概念验证确认。在验证之前，路线文档只能把 Baritone 定义为候选执行器，不能承诺直接集成。

来源：[Baritone 主仓库](https://github.com/cabaletta/baritone)、[Baritone API 文档](https://baritone.leijurv.com/)

## Mineflayer 与 Voyager

Mineflayer 是 Node.js 的高层 Minecraft Bot API，当前 README 列出实体和方块感知、物理移动、攻击、库存、合成、箱子、挖掘、建造和插件生态。官方推荐的插件覆盖 A* 寻路、PvP、自动进食、工具选择和采集方块。它适合验证工具契约、事件模型和外部 Agent，但 Bot 通过协议作为独立客户端连接，不是游戏内 Mod 的身体。

Voyager 使用自动课程、可增长的可执行技能库、错误反馈和自验证式提示循环。它证明了“高层 LLM + 可组合技能 + 执行反馈”适合 Minecraft 的开放式长期任务。Strata 可以借鉴技能库和失败反馈的语义，而不直接采用 Voyager 的 Node.js 身体。

来源：[Mineflayer 主仓库](https://github.com/PrismarineJS/mineflayer)、[Mineflayer Pathfinder](https://github.com/PrismarineJS/mineflayer-pathfinder)、[Mineflayer CollectBlock](https://github.com/PrismarineJS/mineflayer-collectblock)、[Voyager 主仓库](https://github.com/MineDojo/Voyager)、[Voyager 论文](https://arxiv.org/abs/2305.16291)

## 版本和加载器候选

### Fabric 1.21.11

- Numen README 声明支持 Fabric 1.21.11，Java 21。
- VexBot 官方 Wiki 声明支持 Fabric 1.21.11，服务端安装，Java 21。
- Baritone 仓库列出 Fabric 1.21.11 构建。
- Fabric 官方文档提供 Loader、Entrypoint、Mixin、映射和开发环境文档。1.20.5 及更高版本推荐 Java 21。
- 1.21.11 仍使用传统映射体系，和 26.x 的非混淆类名及 Java 25 环境不同，首发端口风险更低。

### 26.x

26.x 具备更清晰的类名和较新的运行时，但需要 Java 25，并且组件之间的版本重合较小。Numen 当前 README 声明到 26.2，VexBot 和 Baritone 已列到 26.3。若优先追最新游戏版本，可以在第一版稳定后按能力层接口端口，而不重写 Agent 核心。

### NeoForge

NeoForge 有官方文档和成熟的内容模组生态，Numen 与 Baritone都有对应构建。当前调研中 VexBot 官方构建只声明 Fabric 和 Paper，因此 NeoForge 不能同时满足“直接复用 VexBot”的路线。

来源：[Fabric 官方开发文档](https://docs.fabricmc.net/develop/loader/)、[Fabric 1.21.1 开发环境](https://github.com/FabricMC/fabric-docs/blob/main/versions/1.21.1/develop/getting-started/setting-up-a-development-environment.md)、[NeoForge 官方文档](https://docs.neoforged.net/)

## Strata 基线的进一步收敛

Q1 已确定后，Numen 基线应锁定 `1.21.11` 分支提交 `977ca0e5c1beaa5e83dc3409c22739e466b6dfec`，而不是默认的 `1.21.1` 分支。两个分支的脑位置和 API 迁移状态不同：`1.21.11` 已有服务端 `CompanionLoop`、服务端大脑注册表和稳定的同伴事件门，默认 `1.21.1` 仍保留客户端 Agent Loop 实现。

这意味着首个 C 路线可以把 Numen 作为服务端大脑和身体生命周期基础，Strata 通过稳定插件门注册工具、任务执行器、事件和反射链。`CompanionLoop`、`CompanionLoops`、`ServerBrains` 等内部类仍需要视为迁移中的实现细节，不能让 Strata 直接依赖。

来源：[Numen 1.21.11 服务端 Agent Loop](https://github.com/Dwinovo/minecraft-numen/blob/977ca0e5c1beaa5e83dc3409c22739e466b6dfec/numen-api/common/src/main/java/com/dwinovo/numen/api/brain/CompanionLoop.java)、[Numen 1.21.11 服务端大脑注册](https://github.com/Dwinovo/minecraft-numen/blob/977ca0e5c1beaa5e83dc3409c22739e466b6dfec/numen-api/common/src/main/java/com/dwinovo/numen/api/brain/ServerBrains.java)、[Numen 1.21.11 插件门](https://github.com/Dwinovo/minecraft-numen/blob/977ca0e5c1beaa5e83dc3409c22739e466b6dfec/numen-api/common/src/main/java/com/dwinovo/numen/api/NumenApi.java)

## 初步组件建议

| 能力 | 首选候选 | 当前判断 | 必须验证的点 |
| --- | --- | --- | --- |
| Agent Loop、工具调度、身体、技能 | Numen API | 最接近目标，优先复用 | API 版本、身体接管、事件订阅、专用服务器行为 |
| 战斗和即时反射 | Strata 战术后端，来源于固定版本的 VexBot 算法 | VexBot 身体和内部调度不能成为核心 ABI | 同体动作端口、MIT 证据、遥测、线程和版本稳定性 |
| 导航、挖掘、建造 | 先复用 Numen 原子动作，评估 Baritone | Baritone API 成熟，但身体模型可能不兼容 | 服务端 fake player 兼容性，线程与 tick 预算 |
| 长期记忆与 RAG | 独立记忆接口，先使用本地持久化和可替换检索后端 | 需要避免把向量数据库绑死在 Mod 包内 | 数据归属、嵌入模型、跨世界隔离、备份和迁移 |
| 外部大脑接入 | Numen MCP / 标准 MCP 适配层 | 已有协议入口，适合调试和高级用户 | 权限、停机、单 Agent 接管一致性 |
| 参考型外部 Bot | Mineflayer、Voyager | 用于设计和测试思想，不作为最终 Mod 运行时 | 是否保留独立实验目录 |

## 风险与实现阶段验证项

1. Numen 的“内置大脑”在当前版本中可能已经在服务端运行，旧版文档仍有客户端 Agent Loop 描述。路线必须锁定具体基线版本和代码提交，不能只写“使用 Numen”。
2. VexBot 的公开 API 文档描述了 Bot 生命周期和事件，但尚未证明它能把控制权交给 Numen 的 `ServerPlayer`。当前路线改为移植算法到 Strata 身体端口，这仍需做小型同体概念验证。
3. “本地 RAG”可能指同进程的本地数据库，也可能指本机 sidecar 服务。两者对 Mod 分发、线程、内存占用和模型依赖不同。
4. “全能”不能直接作为第一阶段验收标准。需要先锁定一个可自动验证的生存纵向切片，再按能力接口扩展到模组化世界、长周期目标和多 Agent 协作。

## 对“Numen 缺少即时响应和战斗”的版本核对

用户最初描述的缺口对应 Numen 的早期形态。当前 `1.21.1` 分支已经把身体调度明确分为反射、同步动作、当前任务和空闲姿态，反射在每个服务端 tick 参与选择，并且通过 `BrainChains` 暴露给内容插件。

当前内置 Minecraft 插件已经登记以下生存反射链：摔落缓冲、换气、逃跑、自卫和脱困。自卫链会在危险靠近时自动创建与 `minecraft.fight.attack` 共用的战斗任务，逃跑链会在无法承受或没有可用武器时抢占身体，无法脱身时再把身体交还给战斗。工具层还提供原生近战、弓、弩和 `fight.clear` 等能力。

因此，Strata 的第一项验证不应直接假设“Numen 没有反射层”，而应测量当前 Numen 反射层在用户关心的场景中是否足够。需要至少覆盖挖掘中遭遇僵尸、苦力怕逼近、主人受袭、摔落或岩浆、战斗结束后恢复原任务五类场景。

来源：[Numen 身体调度器](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/numen-api/common/src/main/java/com/dwinovo/numen/api/task/CompanionBrain.java)、[Numen 反射调度契约](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/numen-api/common/src/main/java/com/dwinovo/numen/api/task/TaskSelector.java)、[Numen 自卫反射](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/plugins/minecraft/common/src/main/java/com/dwinovo/numen/plugins/minecraft/task/chain/MobDefenseChain.java)、[Numen 输入管线](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/docs/input-pipeline.md)

## “接入 VexBot”的三种含义

### 同一身体的控制器接入

这要求 VexBot 的高频战斗控制器直接操作 Numen 的 `NumenPlayer`。当前 Numen 身体是 `final class NumenPlayer extends ServerPlayer`，VexBot 自己的身体是另一种 `BotPlayer extends ServerPlayer`。Java 单继承和两边各自的身体状态、假连接、Mixin 体系使它们不能通过一个普通适配器互换。

VexBot 官方公开 API 暴露的是生成和销毁自己的 Bot、按名称设定追击和注视、装备、解析 Bot 以及死亡事件。公开 API 没有“把 AI 附着到任意 `ServerPlayer`”或“把现有 Bot 的战斗控制器转交给外部身体”的入口。

结论：同一身体接入不能作为当前 API 已支持的能力写进路线。它要么要求 VexBot 提供新的官方接口，要么要求对 Numen 身体抽象和任务类型做深度重构，并自行维护一个兼容 VexBot 的身体实现。

### 两个身体协作

Strata 可以让 Numen 同伴负责长期目标与采集建造，同时生成一个 VexBot 负责护卫或战斗。这种方式可以实际复用 VexBot，但会产生两个身份、两套库存、两个位置和两个任务状态。它不再是“一个 Agent 的两层”，而是一个大脑协调两个身体，只有在用户接受这种产品语义时才成立。

### 能力和方法借鉴

Strata 可以把 VexBot 当作战斗基准和可选测试伙伴，先用 Numen 的 `BrainChains` 和 `Task` 接口实现同体反射，再用 VexBot 场景衡量反应时间、存活率、目标选择和恢复能力。这条路线不依赖 VexBot 的 BotPlayer 内部 ABI，也不会把 VexBot jar 变成核心运行时依赖。

来源：[VexBot 官方扩展说明](https://mods.icondice.org/vexbot/wiki/extensions)、[VexBot 官方入门说明](https://mods.icondice.org/vexbot/wiki/getting-started)、[VexBot 官方命令与 API 说明](https://mods.icondice.org/vexbot/wiki/commands)、[VexBot Modrinth 页面](https://modrinth.com/mod/vexbot)

## Q4/Q5 决策约束

当前 API 下，下面三个目标不能同时无成本满足：保持一个统一的 Numen Agent 身体、直接复用 VexBot 的原生战斗控制器、只写少量胶水代码并保留低维护风险。决策时需要先确定哪一个优先级最高。

| 路线 | 统一身体 | 复用 VexBot 原生战斗 | 自研与维护量 | 主要代价 |
| --- | --- | --- | --- | --- |
| Numen 身体 + Numen 反射扩展，VexBot 做基准或可选协作 | 是 | 否 | 低 | 不能直接使用 VexBot 控制器 |
| Numen 身体 + 对 VexBot 的新官方控制接口 | 是 | 可能 | 中 | 依赖 VexBot 作者提供接口，时间不可控 |
| 深度重构身体抽象，兼容 VexBot BotPlayer | 可能 | 是 | 高 | fork、Mixin、身体状态和任务系统都要长期维护 |
| Numen 大脑协调 Numen 身体和 VexBot 身体 | 否 | 是 | 中高 | 两个实体的身份、状态和任务需要协调 |

## C 路线的可行形态

“深度重构”不应直接把 `NumenPlayer` 改成 VexBot 的 `BotPlayer` 子类。两者都已经是 `ServerPlayer` 子类，且各自拥有假连接、实体 tick、动作包和大量 Mixin 假设，Java 单继承无法把它们简单拼接。

更可行的 C 路线是把 VexBot 的战斗算法抽成 Strata 的战术后端，让它接收一个统一的 Numen 身体端口：

1. 保留 Numen 的 `NumenPlayer`、背包、权限、客户端包和身体生命周期。
2. 从 VexBot 的 MIT 代码中移植或重构战斗控制器、装备选择、PvP 技巧和必要的路径跟随器，使它们只依赖 `ServerPlayer` 与统一动作端口。
3. 为 Numen 身体提供 VexBot 所需的动作包能力，包括移动、视角、跳跃、攻击、使用物品、快捷栏和持续动作的停止语义。
4. 把战术后端封装成 Numen 的 `Task`/`Reflex`，由 Numen 的单一身体调度器取得控制权。VexBot 算法本身不能拥有第二个 tick 调度器，也不能绕过 Numen 的权限和取消机制。
5. 初始能力归属按可验证的重叠范围划分：战斗执行与 PvP 技巧优先交给 VexBot 后端，采集、合成、建造、容器和长期任务优先交给 Numen，摔落缓冲、换气、脱困等基础生存反射先保留 Numen，逃跑与战斗中的退避通过基准测试决定。

这条路线仍然需要维护 Strata 自己的 VexBot 适配层，且 VexBot 上游内部重构时需要重新同步。它满足“同一身体”和“重叠处选择更强实现”，但不能承诺无修改地复用 VexBot 原 jar。

当前共同基线可锁定为 VexBot `3.2.5+mc1.21.11` 与 Numen `1.21.11` 提交 `977ca0e5...`。VexBot 该版本在 Modrinth 上仍标为 Beta，适合用于 C 路线的概念验证，不应在验证完成前视为稳定发布依赖。

来源：[VexBot 3.2.5 Fabric 1.21.11 版本](https://modrinth.com/plugin/vexbot/version/3.2.5%2Bmc1.21.11)、[VexBot 版本列表](https://modrinth.com/mod/vexbot/versions)


## VexBot 集成概念验证

在锁定架构前，建议只做一个隔离的 1.21.11 Fabric + Java 21 概念验证，不修改 Numen 身体：

1. 以 `compileOnly` 或反射方式加载 VexBot 适配器，服务器启动后调用公开 API 生成一个探针 Bot。
2. 延迟若干 tick 后解析探针的实体类、UUID、标签和线程，调用装备、追击、注视和死亡事件入口。
3. 保持 Numen `NumenPlayer` 同时在场，确认 VexBot 生成的是第二个 `BotPlayer`，并记录两个身体的库存、位置、任务和死亡状态是否完全独立。
4. 用官方 `/vexbot control` 命令测量手动控制入口，再决定 Strata 是否需要双身体编排。

这个验证只回答“可否安全地作为可选协作身体接入”，不把 VexBot 内部控制器当作 Strata 的公共契约。VexBot 的公开 API 没有线程契约，官方版本还包含 opt-out 匿名遥测和可选的远程扩展下载，因此适配器必须把世界变更切回 Fabric 服务端线程，并把遥测与扩展行为明确暴露给管理员。

来源：[VexBot 官方入门文档](https://mods.icondice.org/vexbot/wiki/getting-started)、[VexBot 官方扩展文档](https://mods.icondice.org/vexbot/wiki/extensions)、[VexBot 官方命令文档](https://mods.icondice.org/vexbot/wiki/commands)、[VexBot 版本列表](https://modrinth.com/mod/vexbot/versions)、[非官方 API 复原代码，仅用于接口审计](https://github.com/BoxDevelopment/VexBots-Decompile/blob/main/README.md)

### 许可元数据冲突与用户澄清

对当前 VexBot 版本的审计发现，Modrinth 项目页面与版本页面仍标记为 ARR，但下载 jar 内的 `fabric.mod.json` 自报 `MIT`。用户已补充作者澄清，正确许可为 MIT。本文将该澄清作为当前项目决策依据，同时保留网页元数据不一致的记录。正式发布前仍应把作者澄清或仓库中的 MIT 许可文件保存为可追溯证据，并避免使用未经授权的反编译实现作为唯一来源。

来源：[VexBot Modrinth 项目版本页](https://modrinth.com/mod/vexbot/versions)、[示例 3.2.5 版本页](https://modrinth.com/mod/vexbot/version/9oOr6eNk)


