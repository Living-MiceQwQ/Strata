# Numen 插件契约整理（阶段1 实现依据）

审计对象：`C:\Users\buckx\Desktop\minecraft-numen-audit`，Numen 1.21.11 分支提交 `977ca0e5c1beaa5e83dc3409c22739e466b6dfec`，只读审计，2026-11-29。
本文件是 Strata 阶段1 的实现依据，只记录经源码核实的签名与语义；更长的原始审计报告另见 `2026-11-29-numen-body-port-and-mcp-contract.md`。

## 1. 插件登记

```java
NumenPlugins.register(String namespace, NumenPlugin plugin)            // NumenPlugins.java:69
NumenPlugins.register(String namespace, Unloading unloading, NumenPlugin plugin) // :82
@FunctionalInterface interface NumenPlugin { void setup(NumenApi numen); }       // NumenPlugin.java:19
```

- `namespace`：小写字母开头，`[a-z0-9_]`，不撞语言关键字。Strata 用 `strata`。
- `setup` 里抛异常 → 整个插件已登记项全部撤回，ROSTER 记 FAILED。
- 只在门里登记（`taskRunner`/`on`/`api`/`command`）的插件用默认 `LIVE`；动了门外东西（Mixin、`BrainChains`、自己的加载器监听）必须 `NEEDS_RESTART`。
- `NumenApi` 里与「自定义任务」有关的登记项**只有** `taskRunner`；**没有**登记反射链的门。

```java
<R extends TaskRecord<?>> void taskRunner(Class<R> record, TaskFactory.Runner<R> runner) // NumenApi.java:92
<T> void on(CompanionEvent<T> event, Consumer<T> handler)                                // :45
void api(String group, String summary, Class<?> functions)                               // :74
void registerEventType(String type, boolean alwaysUrgent)                                // :232
void command(LiteralArgumentBuilder<CommandSourceStack> verb)                            // :164
```

## 2. 自定义任务

```java
interface Task {                                              // Task.java:31
    default boolean canRun(NumenPlayer companion) { return true; }
    default Preparation prepare(NumenPlayer companion) { return Preparation.READY; }
    default void start(NumenPlayer companion) { }
    TaskState tick(NumenPlayer companion);                    // 每刻一次；RUNNING 或终态
    void stop(NumenPlayer companion, StopReason why);         // PREEMPTED / REPLACED / BODY_GONE
    default TaskResult result(TaskState terminal) { return null; }  // 必须重写，否则异步结算 NPE
    String name();
}
```

```java
abstract class TaskRecord<V> {                                // TaskRecord.java:42
    protected TaskRecord(String toolName, String toolCallId, long deadlineGameTime) // :96
    protected TaskRecord(ServerCall call, long deadlineGameTime)                    // :104
    static final long NO_DEADLINE = Long.MAX_VALUE / 2;
    public final long getId(); public final String getToolName(); public final String getToolCallId();
    public final TaskState getState(); public final TaskResult getResult();
    public final String publicId(); public final void stop(StopCause cause);
    public String describe();   // 可重写，进 <current_task>
}
```

- **没有序列化契约**：重启恢复靠重放那次调用的 Lua 行（`TaskPersistence`），任务进度不保留。
- `TaskState`：`PENDING, RUNNING, SUCCESS, FAILED, TIMEOUT, CANCELLED`。
- `TaskResult` 静态工厂：`ok(message[,value])`、`fail(message)`、`fail(ErrorKind,message,hint[,data])`、`timeout(message[,data])`、`cancelled(message[,data])`、`stoppedBy(cause)`。
- `TaskFactory.Runner<R>`：`Task create(NumenPlayer, R)`；未登记类型回落 `UnsupportedTask`（tick 即 FAILED，不崩 tick）。
- 派发：
  - `TaskDispatch.setTask(NumenPlayer, TaskRecord<?>)`（:89）→ 当前任务槽（第 3 层）。
  - `TaskDispatch.runSync(NumenPlayer, TaskRecord<?>, Consumer<TaskResult>)`（:54）→ 同步动作层（第 2 层）。
  - `@Fn` 里 `return Job.of(record)` → `Dispatcher` 转 `setTask`（`Dispatcher.java:207-217`）。
- 抢占语义：被反射抢走时只调 `stop(PREEMPTED)`，记录保持 RUNNING、deadline 每冻结刻 +1；回到身体后**不会重调 `start`**，直接继续 `tick`。因此进度放 Task 实例里，不要放 record。
- 取消：`record.stop(StopCause)` → CANCELLED，同一刻结算并给模型一条 `task_finished`。
- 到期判定先于 `tick`：到期那刻不会调 `tick`，`result(TIMEOUT)` 必须能处理。

## 3. 同伴事件（8 个常量，构造器私有）

| 常量 | 负载 | 时点 |
| --- | --- | --- |
| `SPAWN` | `NumenPlayer` | 身体进世界（召唤/唤醒/重生换新身体），已在玩家列表 |
| `REMOVE` | `NumenPlayer` | 身体正在离开世界（休眠/注销/踢出/重生前） |
| `DEATH` | `NumenPlayer` | 死亡流程走完、重生前 |
| `ABORT` | `UUID` | 主人按停止，未做完的活该放弃 |
| `HURT` | `Hurt(companion, DamageSource, float amount)` | 挨了一下，伤害已结算 |
| `RUN_STARTED` | `RunStarted(UUID, long runId)` | 内脑开一轮 |
| `RUN_ENDED` | `RunEnded(UUID, long runId, Outcome, String reason)` | 一轮收尾；`HALTED` 时 reason 含 `halt.external`（外接接管） |
| `TASK_FINISHED` | `TaskFinished(companion, taskId, task, status, result)` | 任何任务收尾恰好一次 |

处理器在服务端主线程同步派发，逐个隔离，抛异常只记日志。

## 4. 身体端口

`NumenPlayer extends ServerPlayer`（`NumenPlayer.java:46`），服务端假玩家，`isClientAuthoritative()==false`。
字段端口：`controls()`、`look()`、`mouse()`、`hotbar()`、`packets()`。

```java
Controls: press(Key) / release(Key) / set(Key, boolean) / held(Key) / releaseAll() / stop()
          enum Key { FORWARD, BACK, LEFT, RIGHT, JUMP, SNEAK, SPRINT }
          jumpWouldToggleFlight()  // 按跳前必须问，否则误切创造飞行
Look:     at(Vec3) / atNearest(AABB) / turn(yaw,pitch) / faceToward(x,z) / steer(yaw,pitch)
          point(BlockPos) / digPoints(BlockPos) / use(BlockPos) / face(BlockPos, Block)
Mouse:    pick() / on(BlockPos) / dig() / attack() / use() / useItem() / stopUse() / release() / releaseAll()
          dig/attack/use 内部过权限层（Refusal.Denied / Asks / Server）
Hotbar:   hold(int slot) / grip(Item)
```

- **仲裁在身体之上**：`CompanionBrain` 每 tick 按「反射 → 同步动作 → 当前任务 → 空闲姿态」选唯一驱动者；换手那一刻 `controls().releaseAll() + mouse().releaseAll()`。外部裸写 `Controls` 会打架（抖动/键泄漏），必须经 `TaskDispatch` 或 `@Fn` 任务。
- 所有端口只在服务端主线程；`tick` 里按的键同一 tick 被物理消费（无 1 tick 延迟）。
- 权限：`Controls`/`Look` 不检查；`Mouse.dig/attack/use` 在动手那一刻问 `Permission.gateFor(companion).judgeLive(action, level)`。直接调 `player.attack(...)` 会绕过权限层，禁止。

## 5. 反射链（门外，阶段2+）

```java
BrainChains.register(int order, Supplier<Task> factory)  // BrainChains.java:28，无撤回
ReflexRegistry.register(Reflex)                          // 只影响系统提示 <instincts>
```

Numen 自带 order：落缓冲 10、换气 20、逃跑 25、自卫 30、脱困 50。插件要排在前面用 5~9。
用 `BrainChains` 的插件必须 `Unloading.NEEDS_RESTART`。反射链写法：一个类同时 `implements Task, Reflex`。

## 6. 身体创建/查询（均为 @Internal，集中封装）

```java
Companions.summonFor(ServerPlayer owner, String name, SummonSetup, Consumer<Summoned>) // 玩家召唤，需在线
Companions.summon(MinecraftServer, UUID owner, String name, ServerLevel, Vec3, Consumer<Arrival>) // 无玩家也行
Companions.bringBack / respawn / dormant / dismiss / dismissByName
CompanionRegistry.get(server).all() / find(uuid) / ownedBy(ownerUuid)
NumenPlayer.findByUuid(server, uuid)   // 此刻在世界里才非 null
```

`/numen player summon <name>` 无权限要求但必须在线玩家；名字 3–16 位 `[A-Za-z0-9_]`。

## 7. 验证入口（阶段1）

- `/numen drive <companion> <lua>`：op 级，完全绕过 LLM。
- 内脑在服务端；主人"在场"=在线 / 外脑连着 / 渠道来访，否则 `Hold.AWAY`。
- MCP：`config/numen/server/mcp_server.json` 默认关闭；开 `enabled:true`；`/numen token create brain all`；端点 `http://host:8765/mcp`；**连着即接管（无握手），断开即交还**。

## 8. 官方第三方样例

`tools/third-party-nav/`（NeoForge）：`MyNav` 里 `NumenPlugins.register` + `numen.api(...)` + `TaskFactory.register`，`NavApi` 里 `@Fn static Job<Arrived> go(ServerCall, Cell)`，`GoRecord extends TaskRecord`，`GoTask implements Task`。编译期只给瘦 api jar（classifier `api`）。
