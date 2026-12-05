# 阶段3进度：同体战术后端

日期：2026-12-02（Asia/Shanghai）
状态：**阶段3完成**

## 已完成

- Numen 以 Loader 0.19.3 重建，VexBot 3.2.5+mc1.21.11 与 Numen、Strata 同服加载。证据见 [Loader 回归记录](./phase-1-loader-revalidation.md)。
- 通过 Numen 公共 `BrainChains` 注册 `VexCombatChain`，顺序位于逃跑链之后、原生 `MobDefenseChain` 之前。
- 增加实验开关 `-Dstrata.vex.tactics.enabled=true`。默认关闭，关闭时由 Numen 原生反射保持现有行为。
- 近战最小切片已实现：有界敌对生物筛选、同体接近、视角、冷却窗口攻击、目标消失收场、权限或动作失败熔断。
- 所有动作走 `BodyPort`。战术代码不保存 `NumenPlayer` 或 VexBot `BotPlayer` 作为跨身体引用。
- 真实服务器已验证同一具 Numen 身体完成近战接管、目标击杀和成功交还。
- 真实服务器已验证 `deny attack(hostile)` 返回结构化 `DENIED` 并触发 40 tick 熔断。
- 目标筛选增加中心距离边界，避免包围盒膨胀把超过 12 格的实体纳入候选。日志验收脚本见 [阶段3实服验收记录](./phase-3-acceptance.md)。
- `./gradlew.bat test` 和 `./gradlew.bat clean build` 通过，生产 remap jar 的 Loader 依赖已展开为 `>=0.19.3`。
- 阶段3 live driver 已验证战斗抢占、成功交还、原任务保留和 20 Agent tick 采样。能力归属见 [能力对照与唯一控制器验证](./phase-3-capability-ownership.md)。

## 真实服务器冒烟

使用 Numen 开发服务器、VexBot 同服、`JAVA_TOOL_OPTIONS=-Dstrata.vex.tactics.enabled=true` 启动。服务器同时加载 Fabric Loader 0.19.3、Numen、Strata、VexBot，主人生成 `StrataProbe` 身体没有再出现 API 链接错误，服务端可正常关停。

本轮使用独立的 `strata-phase3` 外部测试世界，在普通难度和已装备铁剑的身体上完成战斗场景。Vex 链先记录候选和接管，再记录 `SUCCESS` 交还。权限拒绝场景记录 `DENIED` 与 40 tick 熔断。目标半径修正后的所有接管距离不超过 12 格。详细时间戳和命令见 [阶段3实服验收记录](./phase-3-acceptance.md)。

## 本轮修正的构建问题

第一次用 Numen 开发服务器加载 Strata 的生产 remap jar 时，生成身体触发 `NoSuchMethodError`。原因是开发运行配置需要 Strata 的 dev jar，生产 remap jar 不能直接放进 Numen 的开发 `runServer` mods 目录。改用 `build/devlibs/strata-0.1.0-dev.jar` 后，生成身体和阶段1探针恢复正常。生产发行 jar 仍用于最终服务端，构建资源输入已补上 Loader、Minecraft 和 Java 版本属性，避免清单缓存旧版本。

## 阶段3边界

阶段3退出时，VexBot 的完整盾牌、治疗、远程、PvP 和高级移动状态机没有全部移植。阶段5已经完成盾牌、治疗、远程和响应式 PvP 的同体切片，阶段3交付的近战战术后端、失败熔断、任务恢复和唯一控制器边界继续作为这些模式的调度基础。
