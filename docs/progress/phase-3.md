# 阶段3进度：同体战术后端

日期：2026-11-29（Asia/Shanghai）  
状态：**P3.0 完成，P3.1 已实现但未完成战斗验收**

## 已完成

- Numen 以 Loader 0.19.3 重建，VexBot 3.2.5+mc1.21.11 与 Numen、Strata 同服加载。证据见 [Loader 回归记录](./phase-1-loader-revalidation.md)。
- 通过 Numen 公共 `BrainChains` 注册 `VexCombatChain`，顺序位于逃跑链之后、原生 `MobDefenseChain` 之前。
- 增加实验开关 `-Dstrata.vex.tactics.enabled=true`。默认关闭，关闭时由 Numen 原生反射保持现有行为。
- 近战最小切片已实现：有界敌对生物筛选、同体接近、视角、冷却窗口攻击、目标消失收场、权限或动作失败熔断。
- 所有动作走 `BodyPort`。战术代码不保存 `NumenPlayer` 或 VexBot `BotPlayer` 作为跨身体引用。
- `./gradlew.bat test` 和 `./gradlew.bat clean build` 通过，生产 remap jar 的 Loader 依赖已展开为 `>=0.19.3`。

## 真实服务器冒烟

使用 Numen 开发服务器、VexBot 同服、`JAVA_TOOL_OPTIONS=-Dstrata.vex.tactics.enabled=true` 启动。服务器同时加载 Fabric Loader 0.19.3、Numen、Strata、VexBot，主人生成 `StrataProbe` 身体没有再出现 API 链接错误，服务端可正常关停。

本次冒烟没有作为战斗通过证据。世界最初处于和平难度，切换到普通难度后生成僵尸，Numen 原生 `FleeChain` 因身体血量和威胁判据先接管，实验链的攻击、熔断和交还还需要隔离场景验证。当前只能确认注册、开关、同服加载和身体生命周期没有破坏。

## 本轮修正的构建问题

第一次用 Numen 开发服务器加载 Strata 的生产 remap jar 时，生成身体触发 `NoSuchMethodError`。原因是开发运行配置需要 Strata 的 dev jar，生产 remap jar 不能直接放进 Numen 的开发 `runServer` mods 目录。改用 `build/devlibs/strata-0.1.0-dev.jar` 后，生成身体和阶段1探针恢复正常。生产发行 jar 仍用于最终服务端，构建资源输入已补上 Loader、Minecraft 和 Java 版本属性，避免清单缓存旧版本。

## 未完成

- P3.1 的攻击、停止、抢占、权限拒绝和原任务恢复场景。
- 装备评分、盾牌、治疗、战斗退避和 Vex 行为规格对照。
- 20 个 Agent 的 MSPT 压力测量。

下一步先把战斗场景固定为可重复的非和平世界和已装备身体，再验证 Vex 链与 Numen 原生链的唯一控制权。
