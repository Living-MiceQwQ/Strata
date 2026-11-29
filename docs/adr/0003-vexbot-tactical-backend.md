---
status: accepted
---

# 以 VexBot 战术后端接入同一身体

Strata 不把 VexBot 的 `BotPlayer` 当作 Numen 身体，也不把 VexBot 的独立 Bot 作为默认协作对象。首选路线是固定 VexBot `3.2.5+mc1.21.11`，移植所需的 MIT 战斗控制器、装备选择、PvP 技巧和相关路径逻辑，让它们通过统一身体端口操作 NumenPlayer。移植代码保留 VexBot 的许可和来源记录。

VexBot 的原 jar、内部 AI 调度和 BotPlayer 专属 Mixin 不成为 Strata 的稳定 ABI。公开 API 没有把任意 `ServerPlayer` 交给 Vex 战斗控制器的入口，因此同体路线先以固定版本的行为规格和选定算法实现落到 `BodyPort`。VexBot 版本、方法存在性、线程行为和 Beta 状态都在基准边界验证，缺失能力必须可降级。

