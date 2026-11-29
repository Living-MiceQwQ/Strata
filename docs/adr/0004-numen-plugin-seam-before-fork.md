---
status: accepted
---

# 先使用 Numen 公共插件门，再局部 fork

Strata 首先锁定 Numen `1.21.11` 提交 `977ca0e5c1beaa5e83dc3409c22739e466b6dfec`，通过 `NumenPlugins`、`NumenApi`、任务执行器、同伴事件和身体公开 API 接入。Strata 不直接依赖 `CompanionLoop`、`CompanionLoops`、`ServerBrains` 等迁移中的内部类。

只有当同体战术后端、控制权仲裁、记忆持久化或 MCP 接管语义无法通过公共门完成时，才局部 fork Numen。这样可以保留上游更新路径，避免一开始复制整个 Agent Loop、身体生命周期和多加载器工程。

