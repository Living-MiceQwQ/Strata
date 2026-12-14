# 叠层 / Strata

Strata 是 Minecraft Java Edition 的自主 Agent 模组。Numen 管理模型、任务、寻路和生存工作，VexBot 补充战斗、局部撤离和闲时维护。两者在同一具同伴身体上执行，由 Numen 按游戏刻分配控制权。 [能力归属](docs/adr/0003-vexbot-tactical-backend.md)

## 0.2.1 更新内容

新增需求清单、海床掘进、末影龙战斗适配和事件队列保护。升级脚本时请移除 `strata.work.dig` 的 `collect` 参数。详见 [更新说明与迁移指南](docs/release-0.2.1.md)。

## 主要功能

- **战斗与撤离**。主动攻击和自动自卫对同一目标共用战斗状态。敌怪锁定同伴后，近战威胁距离为 5 格，远程为 10 格。缺少可用盾牌和弓弩时，受 5 格外、10 格内的远程敌怪威胁会撤离。末影人按普通近战威胁处理。按护甲折算的有效生命值降至 8 及以下触发低血量撤退，恢复到 14 及以上解除低血量条件。Numen 的 `FleeChain` 负责自动撤离，入水时优先找低岸，VexBot 可在撤离途中开始治疗或吃完手上那一口。
- **危险反射**。依据引信、弹道和盾牌生效时间处理爆炸与弹射物，能及时击中时反弹恶魂火球。新增火焰与熔岩自救，按环境和随身物资尝试脱离危险与灭火。封顶水域按氧气余量和路线耗时选择换气点，必要时尝试放门或开气孔。停留作业时抵消水流推力。
- **行军与施工**。斜向移动和坠落用完整碰撞箱计算碰撞与落点，计入向上的尖滴水石造成的额外摔伤。快速下落时可在空中微调入水，必要时使用落地缓冲。浅水中可以行军到站，落地后从实际位置恢复寻路。清障会切换随身的合适工具，并在缺少工具时报告。寻路检查可能触发浮空重力方块或使脚下的倒挂尖滴水石坠落的操作。
- **生存与补给**。空闲和行军期间可以自动进食，装备损坏后按原槽位换上合用备品。生存储备提醒检查水桶、工具与装备耐久、空余格子，以及普通食物的储备分数。普通食物的下限为 150 FRP，按每件的饱食度加上 0.7 倍饱和度计算。不同材质的镐合计需要 500 点剩余耐久。
- **任务与模型**。等待在后台计时，到点回报排入普通队列。模型上下文精简重复的旧诊断、饥饿和换气倒计时，紧急自救由游戏内反射处理。生存物资提醒合并为最新一份，生成时的兼容性探针改为显式开启。
- **Lua 作业入口**。定点行军和探索使用 Numen，主动攻击、玩家护卫和指定距离撤离通过 Strata 派发。合并合成与采掘入口，支持按成品选择工作台与配方、指定配方合成、按数量挖掘及拾取本次掉落物。

### 从 0.1.0 升级

在 `mods/` 中用 `strata-0.2.1.jar` 替换旧版 Strata。手写 Lua 脚本可按下表更新。 [版本差异](https://github.com/Living-MiceQwQ/Strata/compare/v0.1.0...v0.2.1)

| 旧调用 | 0.2.1 调用 |
| --- | --- |
| `strata.vex.travel`、`strata.vex.explore` | `numen.move.walk`、`numen.move.explore` |
| `numen.fight.attack`、`numen.move.follow`、`numen.move.away` | `strata.vex.attack`、`strata.vex.follow`、`strata.vex.retreat` |
| `strata.vex.mine`、`strata.vex.harvest`、`numen.work.dig`、`numen.work.mine` | `strata.work.dig`，任务期间自动追踪本次掉落物 |
| `numen.inv.craft` | `numen.inv.make({recipe = "minecraft:bread", count = 1})` |
| `strata.vex.clear` | 扫描目标后逐个调用 `strata.vex.attack` |
| `strata.vex.status()` | 游戏内管理命令 `/numen strata vex status` |

## 安装

使用 **Minecraft Java Edition 1.21.11、Fabric Loader 0.19.3 或以上、Java 21**。在 Fabric 服务端的 `mods/` 中放入以下四个 JAR。单人档使用客户端实例的 `mods/`。

| 模组 | 版本 | 下载 |
| --- | --- | --- |
| Strata | `0.2.1` | [GitHub Release](https://github.com/Living-MiceQwQ/Strata/releases/tag/v0.2.1) 中的 `strata-0.2.1.jar` |
| Numen | `0.1.5-beta`，Fabric 1.21.11 | [官方 Release](https://github.com/Dwinovo/minecraft-numen/releases/tag/v0.1.5-1.21.11-beta) 中的 `numen-fabric-1.21.11-0.1.5.jar` |
| VexBot | `3.2.34+mc1.21.11`，Fabric | [Modrinth 版本页](https://modrinth.com/plugin/vexbot/version/k9luRQEr) |
| Fabric API | `0.139.5+1.21.11` | [Modrinth 版本页](https://modrinth.com/mod/fabric-api/version/0.139.5%2B1.21.11) |

Numen 的 Fabric JAR 已包含 Numen API。使用 Numen 设置面板的玩家需要在自己的 Fabric 客户端安装 Numen 和 Fabric API。 [Numen 快速开始](https://github.com/Dwinovo/minecraft-numen/tree/v0.1.5-1.21.11-beta#快速开始)

## 使用

1. 进游戏按 `N` 打开 Numen 面板，创建模型档案并填入自己的 API Key。选择 OpenCode Go 时，按服务文档配置协议、Base URL 和模型 ID。Strata 会为 `opencode-go` 档案补充会话标识。 [OpenCode Go API](https://opencode.ai/docs/console/go/)
2. 在面板召唤同伴并绑定模型档案。也可以先执行 `/numen player summon Strata`，再用 `/numen companion Strata profile <档案ID>` 绑定。 [Numen 文档](https://numen.dwinovo.cn/)
3. 在游戏内对同伴下达目标，例如 `/numen chat Strata 跟随我，遇到敌怪时自卫，安全后继续跟随`。

Vex 执行默认开启。专用服务器可用 JVM 参数 `-Dstrata.vex.pvp.enabled=true` 启用 PvP。攻击和世界交互由 Numen 的权限规则裁决。

隔墙目标若持续不可见、无法接近，也未造成新的伤害，同伴会退出自动战斗。

定点行军和定向探索使用 `numen.move.walk` 与 `numen.move.explore`。指定方块、区域或资源簇用 `strata.work.dig`，用 `count` 限量。采掘期间会临时追踪本次掉落物，回执中的 `picked` 表示实际拾取量。VexBot 在战斗和空闲时按条件补给、治疗和维护装备。

自动拾取按需求清单筛选半径 8 格内的掉落物，以及自己击杀或挖掘产生、仍可追踪的远处掉落物，排除自己丢弃的物品。默认需求包括木材、矿产、作物、食物、弓弩箭、羊毛和指定生物掉落物。用 `strata.needs.list({page=1})` 分页查看，`strata.needs.get("bread")` 查询，`strata.needs.set("cobblestone",{count=64,priority=5})` 设置库存目标。数量 -1 表示不限量，0 表示禁用。`strata.needs.remove("bow")` 停止自动捡弓，`strata.needs.reset()` 恢复默认值。

`numen.move.walk` 精确指向已加载的传送门时，仅本次行军放行对应类型。经过连续 40 个适合行船的水面路径点时提醒用船，在下界路线穿过绯红森林且未穿金甲时提醒换装。模型队列会合并已处理的重复反射并保护主人指令、紧急告警和任务回执。详见 [AgentLoop 事件保护](docs/agent-loop.md)。

水下行军保留同一个 `walk`。在已加载、可验证的地形里比较普通路线与海床入口。海床入口需要能回收的门、可封口的方块、允许开挖的三格竖井、完整的侧壁与底面，以及可继续到目标的路线。工具、氧气、视线和权限不满足时可能停止。默认向 `numen:throwaway` 标签补充圆石、深板岩圆石、泥土、下界岩、石头和凝灰岩，服务器可用数据包覆盖。

主动攻击指定目标用 `strata.vex.attack`，附近敌怪由自动自卫处理。跟随用 `strata.vex.follow('owner', 30)`，默认持续 60 秒，支持玩家阵型和鞘翅护卫。指定距离撤离用 `strata.vex.retreat`。

`numen.inv.make("minecraft:bread", 12)` 按成品选配方，并在需要时打开工作台。`numen.inv.make({recipe = "minecraft:bread", count = 12})` 在当前合成格执行指定配方并返回合成回执。

管理员可以用以下命令验证当前同伴。行军坐标请换成相应存档中的可达位置。

```text
/numen strata vex status
/numen drive Strata return numen.move.walk({x = 120, y = 64, z = -35})
/numen drive Strata return strata.vex.follow('owner', 5)
```

启用 PvP 后，管理员可用 `/numen strata vex skirmish <秒数>` 让自己的同伴进行限时自由对战。可选的开荒流程通过 JVM 参数 `-Dstrata.survival.enabled=true` 启用，提供 `strata.survival.run` 和管理员命令 `/numen strata survival status`。

## 构建与开发

从源码运行 `./gradlew build`，Windows 使用 `gradlew.bat build`。安装包位于 `build/libs/strata-0.2.1.jar`。 [构建与依赖锁定](docs/build-lock.md) · [路线图](docs/roadmap.md)

Strata 源代码采用 MIT 许可证。Numen、VexBot 和 Fabric API 通过各自的项目分发。 [MIT 许可证](LICENSE)
