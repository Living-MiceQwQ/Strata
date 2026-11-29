---
status: accepted
---

# Numen 身体是唯一控制对象

Strata 使用 Numen 的 `NumenPlayer` 作为唯一 Agent 身体，由 Numen 的服务端任务调度器统一仲裁控制权。VexBot 战术能力必须以 Strata 的 `Task` 或 `Reflex` 进入这套调度，不能让 VexBot 与 Numen 各自运行一个身体控制循环。这样可以保留同一生命、库存、位置、权限、取消和任务恢复语义。

直接把 NumenPlayer 和 VexBot BotPlayer 通过继承拼接、或让两个假玩家协作，都会破坏同一 Agent 身体的语义，作为后备实验路线保留，不作为首发架构。

