# 叠层 / Strata

Strata 是 Minecraft Java Edition 的自主 Agent 模组。Numen 提供模型、记忆和任务调度，VexBot 负责战斗、移动和补给。两者在同一具同伴身体上执行，由 Numen 按游戏刻分配控制权。 [能力归属](docs/adr/0003-vexbot-tactical-backend.md)

## 安装

使用 **Minecraft Java Edition 1.21.11、Fabric Loader 0.19.3 或以上、Java 21**。在 Fabric 服务端的 `mods/` 中放入以下四个 JAR。单人档使用客户端实例的 `mods/`。

| 模组 | 版本 | 下载 |
| --- | --- | --- |
| Strata | `0.2.0` | [GitHub Release](https://github.com/Living-MiceQwQ/Strata/releases/tag/v0.2.0) 中的 `strata-0.2.0.jar` |
| Numen | `0.1.5-beta`，Fabric 1.21.11 | [官方 Release](https://github.com/Dwinovo/minecraft-numen/releases/tag/v0.1.5-1.21.11-beta) 中的 `numen-fabric-1.21.11-0.1.5.jar` |
| VexBot | `3.2.34+mc1.21.11`，Fabric | [Modrinth 版本页](https://modrinth.com/plugin/vexbot/version/k9luRQEr) |
| Fabric API | `0.139.5+1.21.11` | [Modrinth 版本页](https://modrinth.com/mod/fabric-api/version/0.139.5%2B1.21.11) |

Numen 的 Fabric JAR 已包含 Numen API。使用 Numen 设置面板的玩家需要在自己的 Fabric 客户端安装 Numen 和 Fabric API。 [Numen 快速开始](https://github.com/Dwinovo/minecraft-numen/tree/v0.1.5-1.21.11-beta#快速开始)

## 使用

1. 进游戏按 `N` 打开 Numen 面板，创建模型档案并填入自己的 API Key。选择 OpenCode Go 时，按服务文档配置协议、Base URL 和模型 ID。Strata 会为 `opencode-go` 档案补充会话标识。 [OpenCode Go API](https://opencode.ai/docs/console/go/)
2. 在面板召唤同伴并绑定模型档案。也可以先执行 `/numen player summon Strata`，再用 `/numen companion Strata profile <档案ID>` 绑定。 [Numen 文档](https://numen.dwinovo.cn/)
3. 在游戏内对同伴下达目标，例如 `/numen chat Strata 跟随我，遇到敌怪时自卫，安全后继续跟随`。

Vex 执行默认开启。专用服务器可用 JVM 参数 `-Dstrata.vex.pvp.enabled=true` 启用 PvP。攻击和世界交互由 Numen 的权限规则裁决。

同伴会躲避即将引爆的苦力怕和已点燃的 TNT。在能及时举盾时格挡，脱险后继续原任务。隔墙目标若迟迟无法接近，也没有造成新伤害，同伴会退出自动战斗。

模型通过 `strata.vex` 下达战斗、移动、挖掘和补给指令。坐标行军、玩家跟随、近距离撤退和整块区域开采使用 VexBot。精确站位可用 `strata.vex.travel(位置, 0)`，需要指定资源簇并拾取这次挖出的物资时用 `strata.vex.harvest(资源簇)`。这些特殊动作由统一入口调度，Numen 仍提供合成、建造和容器操作。自动自卫继续支持 Numen 兜底。

手写 Lua 脚本中的旧 `numen.fight` 入口请改用 `strata.vex.attack` 或 `strata.vex.clear`。旧的 `walk`、`follow`、`away`、`explore`、`dig` 和 `work.mine` 分别对应 `strata.vex.travel`、`strata.vex.follow`、`strata.vex.retreat`、`strata.vex.explore`、`strata.vex.mine` 和 `strata.vex.harvest`。跟随主人可写作 `strata.vex.follow('owner', 30)`，逐格挖掘时可把目标方块放在同一张列表里交给 `strata.vex.mine`。

管理员可以用以下 Lua 命令验证当前同伴。行军坐标请换成相应存档中的可达位置。

```text
/numen drive Strata return strata.vex.status()
/numen drive Strata return strata.vex.travel({x = 120, y = 64, z = -35})
/numen drive Strata return strata.vex.clear(12)
```

## 构建与开发

从源码运行 `./gradlew build`，Windows 使用 `gradlew.bat build`。安装包位于 `build/libs/strata-0.2.0.jar`。 [构建与依赖锁定](docs/build-lock.md) · [路线图](docs/roadmap.md)

Strata 源代码采用 MIT 许可证。Numen、VexBot 和 Fabric API 通过各自的项目分发。 [MIT 许可证](LICENSE)
