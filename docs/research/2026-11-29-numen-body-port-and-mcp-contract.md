# Numen 身体端口与 MCP 接管契约报告

**审计对象**：`C:\Users\buckx\Desktop\minecraft-numen-audit`
**分支/提交**：Numen 1.21.11，`977ca0e5c1beaa5e83dc3409c22739e466b6dfec`
（`git log -1`：`977ca0e build(release): Paper 端暂不发布,成品目录不收它的包`）
**平台**：Minecraft Fabric/NeoForge 模组，Java 21，Mojang 官方映射（mojmap）
**方式**：纯只读审阅，未修改任何文件、未构建

## 路径缩写（全文引用用）

| 缩写 | 实际路径 |
|---|---|
| `API/` | `numen-api/common/src/main/java/com/dwinovo/numen/api/` |
| `APIC/` | `numen-api/common/src/client/java/com/dwinovo/numen/api/` |
| `AG/` | `agent/src/main/java/com/dwinovo/numen/api/agent/` |
| `MCP/` | `mcp/src/main/java/com/dwinovo/numen/mcp/` |
| `NUMEN/` | `numen/common/src/main/java/com/dwinovo/numen/` |
| `PATH/` | `numen/pathing/src/main/java/com/dwinovo/numen/pathing/` |
| `GT/` | `numen/common/src/gametest/java/com/dwinovo/numen/gametest/` |

模块划分见 `settings.gradle`：`numen:common|fabric|neoforge|paper`、`numen-api:common|fabric|neoforge|paper`、`agent`、`ai`、`script`、`mcp`、`permission`、`store`、`ui`、`lua`、`numen:pathing`、`bench`、`plugins:*`。

---

# 0. 结论摘要（TL;DR，供 Strata 直接决策）

1. **身体是服务端假玩家**：`NumenPlayer extends ServerPlayer`，住在服务端玩家列表里，**没有客户端**。它的每刻物理完全由 `NumenPlayer.tick()` → `Physics.step(this, controls)` 在服务端算出来，`isClientAuthoritative()` 返回 `false`。
2. **输入端口是"一副键盘 + 一个视角 + 一个鼠标 + 一个快捷栏 + 一组代发客户端包"**：`Controls` / `Look` / `Mouse` / `Hotbar` / `ClientPackets`，都是 `NumenPlayer` 的 final 字段，通过 `controls()` / `look()` / `mouse()` / `hotbar()` / `packets()` 取得。**`Controls` 里没有任何所有权、锁或仲裁**——纯 `EnumSet<Key>` 状态，谁写谁算。
3. **真正的仲裁在身体之上、不在身体里**：`CompanionBrain`（`API/task/CompanionBrain.java:31`）每 tick 用固定四层选出唯一"驱动者"：反射 → 同步动作 → 当前任务 → 空闲姿态（`TaskSelector.select`，`API/task/TaskSelector.java:44`）。**换驱动者的那一刻**调 `letGo()` = `controls().releaseAll()` + `mouse().releaseAll()`（`CompanionBrain.java:98-101`）。**没有"每 tick 清零"**。
4. **因此外部直接写 `Controls` 会与仲裁器打架**，而且有两种方向的坏结果：被任务覆盖（抖动）／你的按键泄漏进下一个任务的 tick（因为没有"任务开始就清键"）。**外部控制器唯一正确的入口是 `TaskDispatch`（占身体槽）或 Lua 程序（`/numen drive` 或 `lua` 工具），而不是裸写 `Controls`。**
5. **MCP 接管没有"接管握手"**：`McpMode.driving(owner, companion)` = 端点开着 && 该主人有一张**已连接**的 `BRAIN` 令牌且其作用域覆盖这只同伴（`API/mcp/server/McpMode.java:279-282`，`MCP/server/McpPresence.java:177-179`）。连着就是接管，断开就是交还——交还**不需要任何调用**，`Hold.EXTERNAL` 是每次推进现算的（`AG/loop/AgentLoop.java:689-700`）。
6. **内置大脑（Agent Loop）跑在服务端**，不是客户端。`CompanionLoop` 的类注释写明"跑在服务端主线程上 / 她的一切只在这里：没有客户端的副本"（`API/brain/CompanionLoop.java:61-73`），客户端源码集（`APIC/`）里只有 UI / 语音 / STT，**没有任何 AgentLoop**。
7. **内脑不需要"主人的客户端"在线，但需要主人"在场"**：`OwnerPresence.present` = 人在游戏里 **或** 外脑连着 **或** 渠道来访中（`API/brain/OwnerPresence.java:28-31`）。三者都没有 → `Hold.AWAY`，内脑不开轮，事件只进收件箱。专用服务器上"没人上线时她不动"就是这个机制，而不是客户端依赖。
8. **召唤不需要权限**：`/numen player summon <name>` 对任何非同伴来源开放（`/numen` 根的 `requires` 只排除 `NumenPlayer` 自己），`Companions.summonFor` 注释明写"谁都能召唤，只要一个名字，不设任何前提"（`API/entity/Companions.java:99-114`）。唯二限制：名字规则 3–16 位 `[A-Za-z0-9_]`、`server.json` 的 `maxCompanions`。
9. **`/numen drive <同伴> <Lua 程序>` 是 op 级、且完全绕过 LLM**（`API/entity/NumenCommands.java:217-224`, `260-275`），走 `ServerPrograms.launch`。这是 Strata 阶段 1 最省事的最小验证入口。
10. **控制台/无玩家也能造身体**：`Companions.summon(server, uuid, name, ownerUuid, level, pos, then)` 与 `CompanionFactory.spawn(...)` 都收 `MinecraftServer`，不需要在线 `ServerPlayer`；GameTest 就是这么造身体的（`numen-api/common/src/testFixtures/.../Bodies.java`）。
11. **两个同名不同物的 "BodySnapshot"**：`API/agent/request/BodySnapshot.java`（网络状态镜像：背包/饱食/效果/座驾，**不含坐标**）与 `PATH/plan/BodySnapshot.java`（规划快照：**含血量**、属性、挖掘、憋气、移动方式，**也不含坐标**）。坐标/朝向/当前目标一律直接读 `NumenPlayer` 或 `RuntimeState.xml()`。
12. **坑**：`Controls` 的 `EnumSet` 非线程安全；`Mouse` 若没人调 `release()`，`digging()` 会永远为真并把后续 `use()` 卡成 `WAITING`。收尾必须显式 `controls().releaseAll(); mouse().releaseAll();`。

---

# 1. 身体端口逐个说明

## 1.1 总表：谁拥有、谁写、什么线程

| 端口 | 类型/位置 | 所有者 | 谁写 | 线程/时机 | 是否只许主线程 |
|---|---|---|---|---|---|
| `NumenPlayer` | `final class ... extends ServerPlayer`，`API/entity/NumenPlayer.java:46` | Numen（`CompanionFactory` 造，`CompanionRegistry` 索引） | 原版 + `Physics.step` | 实体刻 | 是（服务端主线程） |
| `Controls` | `API/entity/Controls.java:36` | 身体（final 字段 `:57`） | 任务/本能（`CompanionBrain` 选出的赢家）、`InputDriver`、测试 | 只被 `Physics.step` 读一次/刻 | 是（无强制，但见 §7） |
| `Look` | `API/entity/Look.java:24` | 身体（`:59`） | 任务（瞄准）、控制器 | 随时，主线程 | 是 |
| `Mouse` | `API/entity/Mouse.java:81` | 身体（`:61`） | 任务（挖/打/用） | **文档明写"只在世界所在的线程上调用"**（`:78`） | 是 |
| `Hotbar` | `API/entity/Hotbar.java:20` | 身体（`:63`） | 任务/工具 | 主线程 | 是 |
| `Sight` | `API/entity/Sight.java:34` | 无状态纯工具 | 只读 | 任意（只读世界） | 建议主线程 |
| `Reach` | `API/entity/Reach.java:16` | 无状态纯几何 | 只读 | 任意 | — |
| `DigTime` | `API/entity/DigTime.java:30` | 无状态纯公式 | 只读 | 任意 | — |
| `BodyAction` | `API/entity/BodyAction.java:10` | 值类型 | 由 `Hotbar` 产出 | — | — |
| `BodyDelta` | `API/entity/BodyDelta.java:19` | 值类型（快照差分） | 由调用方 open/changes | 主线程 | 是 |
| `Physics` | `API/entity/Physics.java:20` | 无状态静态步进 | 只被 `NumenPlayer.tick` 调 | 实体刻 | 是 |
| `Neck` | `API/entity/Neck.java:18` | 值类型（纯） | 由 `Look.steer` 推 | 任意 | — |
| `InputDriver` | `API/entity/InputDriver.java:14` | 无状态，载具专用 | 任务 | 每刻 | 是 |
| `Belongings` | `API/entity/Belongings.java:18` | 值类型（快照） | 调用方 | 主线程 | 是 |
| `Stacks` | `API/entity/Stacks.java:20` | 无状态纯工具 | 只读 | 任意 | — |
| `ClientPackets` | `API/entity/ClientPackets.java:53` | 身体（`:65`） | 所有"替她发客户端包"的地方 | **文档明写"只在服务端线程上用"**（`:51`） | 是 |
| `FakeConnection` | `API/entity/FakeConnection.java:44` | 身体（伪造连接） | 构造一次 | — | 是 |
| `FakeClient` | `API/entity/FakeClient.java:71` | 身体（`:54`） | `CompanionTickDispatcher` 每刻调 `answer()` | 服务端 tick | 是 |

## 1.2 `NumenPlayer`：身体本身

```java
// API/entity/NumenPlayer.java:46
public final class NumenPlayer extends ServerPlayer {
    private UUID ownerUuid;                                   // :51
    private FakeClient fakeClient = new FakeClient(this);      // :54
    private final Controls controls = new Controls();          // :57
    private final Look look = new Look(this);                  // :59
    private final Mouse mouse = new Mouse(this);               // :61
    private final Hotbar hotbar = new Hotbar(this);            // :63
    private final ClientPackets packets = new ClientPackets(this); // :65
```

访问器（全部 `public`，全部返回自身持有的那一份）：

| 签名 | 位置 |
|---|---|
| `Controls controls()` | `:534` |
| `Look look()` | `:539` |
| `Mouse mouse()` | `:544` |
| `Hotbar hotbar()` | `:549` |
| `ClientPackets packets()` | `:554` |
| `FakeClient fakeClient()`（`@Internal`） | `:527` |

其他关键成员：

| 签名 | 位置 | 说明 |
|---|---|---|
| `static NumenPlayer findByUuid(MinecraftServer server, UUID uuid)` | `:362` | 从玩家列表取，不在世界返回 `null` |
| `UUID getOwnerUuid()` / `void setOwnerUuid(UUID)` | `:366` / `:370` | 主人 UUID（跨维度安全） |
| `boolean isOwnedByPlayer(UUID)` | `:375` | UUID 比较，不用原版 `isOwnedBy` |
| `ServerPlayer resolveOwnerPlayer()` | `:380` | 主人在线才有，否则 `null` |
| `boolean isClientAuthoritative()` → `false` | `:447` | **载具/移动的服务端权威开关：这条让她在服务端驱动船、马、她的 `travel`** |
| `PermissionSet permissions()` | `:456` | 跑命令的权限取**主人的**（`Authority.commandPermissions`） |
| `void showAllSkinLayers()` | `:125` | 点全部皮肤层 |
| `boolean pollWokeUp()` / `pollGotHungry()` / `pollInventoryFull()` / `pollOwnerHurt` / `pollCompanionHurt` | `:316` / `:145` / `:194` / `:259` / `:293` | 每 tick 轮询的上报 |
| `void pauseReflex(String)` / `boolean reflexPaused(String)` / `void resumeAllReflexes()` | `:328` / `:338` / `:343` | 任务"按住某条本能"，防抢身体 |
| `<T> T state(Class<T>, Supplier<T>)` | `:357` | 身体级状态槽（按类型一份） |
| `LeftBehind touchedItem(ItemEntity)` / `onEquippedItemBroken` / `brokenGearMark` / `brokenGearSince` | `:178` / `:229` / `:239` / `:244` | 背包满与装备碎的事实采集 |

**tick 的唯一入口（关键）**：

```java
// API/entity/NumenPlayer.java:558
@Override
public void tick() {
    if (isDeadOrDying()) {
        return;                       // 死着不跑物理
    }
    rearmInventoryFull();
    try { super.tick(); } catch (RuntimeException ex) { reportTickFailure(ex); }
    try { Physics.step(this, controls); } catch (RuntimeException ex) { reportTickFailure(ex); }
}
```

> **所有权结论**：`Controls` 由**外部各方**写（任务、本能、控制器），**只有 `Physics.step` 读**，而且**每个实体 tick 恰好读一次**。`NumenPlayer` 本身**不做任何仲裁、不清键**。

## 1.3 `Controls`：键盘（持续按住 / 松开）

```java
// API/entity/Controls.java:38-41
public enum Key { FORWARD, BACK, LEFT, RIGHT, JUMP, SNEAK, SPRINT }
```

| 签名 | 位置 | 语义 |
|---|---|---|
| `void press(Key key)` | `:62` | 按住（幂等） |
| `void release(Key key)` | `:66` | 松开 |
| `void set(Key key, boolean down)` | `:70` | 显式置位 |
| `boolean held(Key key)` | `:78` | 读 |
| `boolean jumpWouldToggleFlight()` | `:86` | 双击跳窗口内、跳键松着时为真（**控制器按跳前应先问，否则会误关创造飞行**） |
| `void releaseAll()` | `:91` | 松全部 |
| `void stop()` | `:96` | 松 `FORWARD/BACK/LEFT/RIGHT/JUMP/SPRINT`，**保留 `SNEAK`** |
| `boolean unfurl(ServerPlayer body)` | `:189` | 展开鞘翅（不等按键） |
| `void apply(ServerPlayer body)`（包私有） | `:104` | **只由 `Physics.step` 调** |
| `void afterTick(ServerPlayer body)`（包私有） | `:142` | 飞着落地就停飞 |

`apply` 就是"原版客户端把按键变成身体输入"的复刻：写 `body.zza` / `body.xxa`、`setJumping`、`setShiftKeyDown`、疾跑条件、创造飞行双击、水里下潜、飞行升降、卡方块推挤（`:104-137`）。

**按 tick 持续按住的正确姿势**：**每个 tick 重新 `press(...)`（幂等），不要指望"按一次一直按着"跨过驱动者变更**。停止用 `release()` / `stop()` / `releaseAll()`。

## 1.4 `Physics`：每刻一次的物理步进

```java
// API/entity/Physics.java:24-34
public static void step(ServerPlayer entity, Controls controls) {
    controls.apply(entity);                                  // 按键 → 输入
    Vec3 before = entity.position();
    entity.doTick();                                          // 原版玩家自己的一刻（走/跳/游/爬）
    controls.afterTick(entity);                               // 飞着落地就停飞
    Vec3 moved = entity.position().subtract(before);
    entity.doCheckFallDamage(moved.x, moved.y, moved.z, entity.onGround());
    entity.checkMovementStatistics(moved.x, moved.y, moved.z);
    entity.level().getChunkSource().move(entity);             // 区块跟着身体
}
```

## 1.5 `Look`：视角

| 签名 | 位置 | 说明 |
|---|---|---|
| `void at(Vec3 point)` | `:40` | 转过去看一点（按鼠标像素取整） |
| `void atNearest(AABB box)` | `:48` | 看碰撞箱上离眼睛最近的点（打实体用） |
| `void turn(float yaw, float pitch)` | `:55` | 转到指定朝向（像素取整） |
| `void faceToward(double x, double z)` | `:60` | 走路时朝某方向，俯仰平视 |
| `void steer(float yaw, float pitch)` | `:69` | **按 `Neck` 模型转一刻**（角速度/角加速有限，顺滑；不取整） |
| `Neck neck()` | `:78` | 颈部此刻状态 |
| `static float yawOf(double dx, double dz)` | `:86` | 原版口径偏航（南为 0） |
| `static float pitchOf(double dx, double dy, double dz)` | `:91` | 原版口径俯仰（向下为正） |
| `Vec3 point(BlockPos pos)` | `:145` | 挖这一格时的瞄点（看不见 → `null`） |
| `List<Vec3> digPoints(BlockPos pos)` | `:159` | 三档候选瞄点 |
| `Sight.Trace use(BlockPos pos)` | `:169` | 用这一格时用得上的那一面 |
| `Faces.Face face(BlockPos target, Block placing)` | `:195` | 放置时点得中的面 |

内部 `rotate()` 同时写 `setYRot` / `setYHeadRot` / `setYBodyRot` / `setXRot`（`:95-100`）。

## 1.6 `Mouse`：左键挖、左键打、右键用

```java
// API/entity/Mouse.java:81
public class Mouse { ... }     // 非 final：测试可派生观察
```

**准星**（不接受调用方给的命中结果，永远自己拾取）：

| 签名 | 位置 |
|---|---|
| `HitResult pick()` | `:189` |
| `BlockHitResult on(BlockPos pos)` | `:212` |
| `BlockHitResult itemRayOn(ClipContext.Fluid fluid, BlockPos pos)` | `:228` |

**左键（挖，需每 tick 调）**：

| 签名 | 位置 | 说明 |
|---|---|---|
| `Strike dig()` | `:271` | 按住左键这一刻；**要连着调好几个 tick 才挖碎** |
| `boolean digging()` | `:245` | 正按在某一格上 |
| `float progress()` | `:250` | 0..1 |
| `boolean stopSent()` | `:258` | 已送过 STOP、方块还在（延迟破坏） |
| `BlockPos pressing()` | `:263` | 按在哪一格 |
| `void release()` | `:373` | **松开：第一轮内送 `ABORT_DESTROY_BLOCK`，进度清零** |

返回类型：

```java
// API/entity/Mouse.java:109-129
public sealed interface Strike {
    record Swinging(boolean pressed) implements Strike {}
    record Broke(BlockPos pos, BlockState before) implements Strike {}
    record Refused(BlockPos pos, Refusal reason) implements Strike {}
    record Missed() implements Strike {}
    Strike SWINGING = new Swinging(true);
    Strike RECOVERING = new Swinging(false);
    Strike MISSED = new Missed();
}
```

**左键（打）**：`Blow attack()`（`:405`）—— 原版一次攻击（伤害/冷却/横扫/击退都是原版），出手前 `setSprinting(false)`，先过权限层。

**右键（用）**：

| 签名 | 位置 | 说明 |
|---|---|---|
| `Use use()` | `:423` | 对方块/实体/手上的东西 |
| `Use use(boolean itemFallthrough)` | `:434` | 是否允许"方块没吃掉就用手里的东西" |
| `Use use(boolean itemFallthrough, Vec3 at)` | `:444` | `at` = 实体被点中的那一点（`INTERACT_AT`） |
| `Use usePath()` | `:462` | 同上，但放置记号记成 `PlacedBlocks.Way.PATH`（垫路） |
| `Use useItem()` | `:474` | 只用手里的东西（吃/喝/拉弓/桶） |
| `void stopUse()` | `:482` | **松开右键**：`releaseUsingItem()` |
| `void releaseAll()` | `:489` | `release() + stopUse()` |
| `static Action placing(Level, BlockHitResult, ItemStack)` | `:595` | 权限层判"这一下会往世界里放东西" |

节奏是原版的：两次右键至少隔 4 刻（`RIGHT_CLICK_DELAY = 4`，`:161`）；挖碎后缓手 `DigTime.cooldown(creative, instant) + 1` 刻（`:343-345`）。

**权限层挂点在身体上，谁都绕不开**：`intents(...)` / `firstRefusal(...)` / `refusal(...)`（`:612-647`）。拒绝有三种：`Refusal.Denied`、`Refusal.Asks`（要问主人）、`Refusal.Server`（服务端退回，例如别的模组取消破坏）。

**停止语义（精确）**：
- `Mouse.release()`：正在挖（`destroying != null && stopped == null`）时送 `ABORT_DESTROY_BLOCK`，然后 `forget()` 清 `destroying / progress / stopped / stoppedState`（`:335-340`, `:373-379`）。
- 已送过 STOP、方块仍在第二轮时，松手**不再送包**，但 `forget()` 照样清状态。
- `stopUse()` 只放 `releaseUsingItem()`。
- **残留**：如果驱动者消失而从不调 `release()`，`digging()` 永远为真、`progress` 永远留着，并且 `use()` 会一直返回 `Use.WAITING`（`:445`）。这是本仓库里最需要 Strata 自己兜底的状态。

## 1.7 `Hotbar`：切格 / 换手 / 拿到手上

```java
// API/entity/Hotbar.java:20-31
public final class Hotbar {
    public static final int OFFHAND = Inventory.SLOT_OFFHAND;     // :23
    public Hotbar(ServerPlayer body)                              // :28
    public Optional<BodyAction> hold(int slot)                    // :38
    public Grip grip(Item item)                                   // :72
    public record Grip(InteractionHand hand, BodyAction action) { // :101
        public boolean ready()                                    // :104
    }
}
```

- `hold(int slot)`：`slot == OFFHAND` → 交换主副手；`slot < 0` → 切到快捷栏一个空格（空手）；否则切格，深处物品走 `pickItem`（中键换进快捷栏）。
- `grip(Item)`：确保手上能右键用上它（含创造模式凭空取一叠 → `BodyAction.Conjured`）。

## 1.8 `Sight` / `Reach` / `DigTime`：纯几何与公式（无状态）

```java
// API/entity/Sight.java:55-66
public record Trace(Vec3 point, boolean reached, Direction face,
                    List<BlockPos> hard, List<BlockPos> soft) {
    public boolean clear(Direction side);
    public boolean clearable(Direction side);
}
```

| 签名 | 位置 |
|---|---|
| `static boolean soft(BlockState)` | `Sight:69` |
| `static Trace trace(BlockGetter, Vec3 eye, Vec3 point, BlockPos target)` | `Sight:77` |
| `static Trace dig(BlockGetter, Vec3 eye, BlockPos target, List<Vec3> points, Predicate<BlockPos> clears)` | `Sight:88` |
| `static List<Vec3> faces(BlockGetter, Vec3 eye, BlockPos target)` | `Sight:102` |
| `static List<Vec3> digPoints(BlockGetter, Vec3 eye, double range, BlockPos target)` | `Sight:118` |
| `static List<BlockPos> cover(BlockGetter, Vec3 eye, double range, BlockPos target)` | `Sight:131` |
| `static Vec3 aim(BlockGetter, BlockPos target, Direction side)` | `Sight:447` |
| `static Vec3 inset(Vec3 onFace, Direction side)` | `Sight:452` |
| `static boolean facing(Vec3 eye, Vec3 onFace, Direction side)` | `Sight:458` |
| `static boolean clickable(BlockGetter, BlockPos)` | `Sight:467` |
| `static boolean open(BlockGetter, BlockPos target, Direction side)` | `Sight:475` |
| `static Trace use(BlockGetter, Vec3 eye, double reach, BlockPos target, Direction side)` | `Sight:486` |
| `Reach.EDGE = 0.05`（`Reach:19`） | |
| `static boolean reaches(Vec3 eye, BlockPos target, double range)` | `Reach:24` |
| `static boolean reaches(Vec3 eye, AABB box, double range)` | `Reach:33` |
| `DigTime.Mining.of(ServerPlayer)` | `DigTime:48` |
| `static int cooldown(boolean creative, boolean instant)` → 5 或 0 | `DigTime:87` |
| `static int ticks(Mining, boolean creative, ItemStack tool, BlockState state, boolean eyeInWater, boolean grounded)` | `DigTime:98` |
| `static int ticks(Mining, boolean creative, ItemStack tool, double efficiency, BlockState state, boolean eyeInWater, boolean grounded)` | `DigTime:104` |
| `static double efficiency(Mining, ItemStack tool)` | `DigTime:120` |

## 1.9 `BodyAction` / `BodyDelta`：动作回执与身体差分

```java
// API/entity/BodyAction.java:10-25
public sealed interface BodyAction {
    record Held(ItemStack stack, int from, int to) implements BodyAction { Item item(); }
    record Conjured(Item item, int to) implements BodyAction {}
}
```

```java
// API/entity/BodyDelta.java
public static BodyDelta open(NumenPlayer her);              // :37
public List<String> changes(NumenPlayer her);               // :42  背包/经验/血量/骑乘
public String broken(NumenPlayer her);                      // :76  用坏的装备
static String healthChange(float before, float after);      // :69
```

`BodyDelta` 是**差分**，不是快照。它只报事实（`inventory: +3 minecraft:diamond`、`health: 20 -> 14`、`now riding …`、`(your … broke while it was …)`），不下结论。

## 1.10 `Neck`：颈部模型（平滑转视角）

```java
// API/entity/Neck.java:18-33
public record Neck(float yaw, float pitch, float yawSpeed, float pitchSpeed) {
    public static final double MAX_SPEED = 16.0;   // 度/刻（=320 度/秒）
    public static final double MAX_ACCEL = 4.0;    // 度/刻²
    public static Neck at(float yaw, float pitch);
    public Neck toward(float targetYaw, float targetPitch);
}
```

纯值：`toward` 不碰身体；`Look.steer` 每刻把它落到身体上。**控制器可以复制同一个 Neck 逐刻推演**，推演朝向与真身体一致（这是它存在的理由，`Neck:10-11`）。

## 1.11 `InputDriver`：载具驾驶

```java
// API/entity/InputDriver.java
private InputDriver() {}
public static void steerVehicle(NumenPlayer p, Vec3 target);  // :31
public static void haltVehicle(NumenPlayer p);                // :48
```

船走原版桨物理（`boat.setInput(...)` + `Services.boats().paddle(boat)`）；马这类生物载具只转朝 + 按住 `FORWARD`。`haltVehicle` = 船停桨 + `p.controls().stop()`。

> 注：`InputDriver:26` 与 `BoatNav:34` 的注释提到 `NumenPlayer.isLocalPlayer`，但该类实际覆写的是 `isClientAuthoritative()`（`NumenPlayer:447`）。**文档略滞后，以代码为准。**

## 1.12 `Belongings` / `Stacks`：背包快照与选叠

```java
// API/entity/Belongings.java
public Belongings(int slots);                       // :25
public static Belongings of(Player body);            // :31
public void copyFrom(Player body);                   // :37
public String changeTo(Player body);                 // :52
public String itemChange(Player body);               // :59
public String experienceChange(Player body);         // :81
```

```java
// API/entity/Stacks.java
public static boolean sameKind(ItemStack a, ItemStack b);          // :26
public record Pick(List<Integer> slots, ItemStack sample, int count) { public int slot(); }  // :37-40
public static Optional<Pick> pick(Inventory inventory, Item item);// :46
public record Kind(ItemStack sample, int count) {}                 // :80
public static List<Kind> kinds(Iterable<ItemStack> stacks);        // :83
```

## 1.13 身体快照：三种，用途不同

**(a) 网络镜像版**（主人客户端收到的那一份，服务端也用它组 `runtime_state`）：

```java
// API/agent/request/BodySnapshot.java:21-25
public record BodySnapshot(boolean loaded, List<ItemStack> items, List<ItemStack> craft,
                           int foodLevel, float saturation, int selectedSlot, ItemStack offhand,
                           List<MobEffectInstance> effects,
                           String vehicle, String bodyState,
                           long receivedAtMs, Nearby nearby) {
    public static BodySnapshot of(NumenStatePayload p, long receivedAtMs);   // :28
    public BodySnapshot withNearby(Nearby nearby);                           // :35
    public ItemStack mainHand();                                             // :41
    public int remainingTicks(MobEffectInstance effect, long nowMs);         // :53
}
```
来源：`RequestStatePayload.snapshot(NumenPlayer)`（`API/network/payload/RequestStatePayload.java:64-88`）——只抄**背包 36 格 + 2×2 合成 + 饱食 + 选中格 + 副手 + 效果 + 座驾 + 插件片段**。**没有坐标、血量、朝向。**

**(b) 规划版**（寻路用，含血量）：

```java
// PATH/plan/BodySnapshot.java:41-43
public record BodySnapshot(BodyStats stats, GameType gameMode, float health, double safeFallDistance,
                           double fallDamageMultiplier, int foodLevel, double waterMovementEfficiency,
                           List<ItemStack> inventory, DigTime.Mining mining, Breath breath, Mobility mobility) {
```
构造：`PATH/api/Snapshots.java:44` `public static BodySnapshot of(ServerPlayer body)`。**仍不含坐标/朝向。**

**(c) 位置/朝向/当前目标**：直接读身体或读渲染好的状态块：

| 想要 | 读法 |
|---|---|
| 坐标 | `NumenPlayer.getX()/getY()/getZ()/position()/blockPosition()`（原版） |
| 朝向 | `getYRot()`、`getXRot()`、`getYHeadRot()` |
| 血量 | `getHealth()` / `getMaxHealth()` |
| 背包 | `getInventory()` 或上面的 `BodySnapshot` |
| 当前目标 | `CompanionTickDispatcher.currentTaskFor(uuid)` → `TaskRecord<?>.engaged(ServerLevel)`（`CompanionTickDispatcher:235-248`, `:217-232`） |
| 当前在打/在用/骑 | `CompanionTickDispatcher.engagedBy(NumenPlayer)`（`:217`） |
| 完整"她此刻的状态"（给模型看的那段） | `CompanionLoop.runtimeState()` → `RuntimeState.xml()`（`AG/request/RuntimeState.java:114`） |

`runtime_state` 的组成（`RuntimeState:118-119`）：`<now>` + `<current_task>` + `<inventory>` + `<effects>` + `<riding>` + 身体片段 + `<nearby>`。

## 1.14 `ClientPackets`：替她发"客户端会发的包"（唯一出口）

```java
// API/entity/ClientPackets.java:53-59
public final class ClientPackets {
    public ClientPackets(ServerPlayer body);
```

| 签名 | 位置 |
|---|---|
| `void respawn()` | `:62` |
| `void acceptTeleport(int id)` | `:68` |
| `void playerLoaded()` | `:73` |
| `void playerAction(ServerboundPlayerActionPacket.Action action, BlockPos pos, Direction face, int sequence)` | `:78` |
| `void pickItem(int slot)` | `:88` |
| `void pickNew(ItemStack stack)` | `:101` |
| `void setCarriedItem(int slot)` | `:121` |
| `void signUpdate(BlockPos pos, boolean front, List<String> lines)` | `:126` |
| `void editBook(int slot, List<String> pages, Optional<String> title)` | `:138` |
| `void renameItem(String name)` | `:143` |
| `void selectTrade(int index)` | `:148` |
| `void setBeacon(Optional<Holder<MobEffect>> primary, Optional<Holder<MobEffect>> secondary)` | `:153` |
| `void menuButton(int button)` | `:158` |
| `void slotState(int slot, boolean enabled)` | `:164` |
| `void flying(boolean flying)` | `:170` |
| `void command(ServerboundPlayerCommandPacket.Action action)` | `:177` |
| `boolean interactAt(Entity target, InteractionHand hand, Vec3 at)` | `:187` |
| `void afterHandled(Runnable readBack)` | `:199` |

**契约**：校验一条也不另写（全在原版收包时做）；**发完必须读回来**（原版拒绝时既不报错也不回话）；写告示牌/写书是异步过滤的，读回要排进 `afterHandled`。类注释：`ClientPackets:37-51`。

## 1.15 `FakeConnection` / `FakeClient`：没有客户端的那一半

```java
// API/entity/FakeConnection.java:43-52
@Internal
public final class FakeConnection extends Connection {
    public FakeConnection() {
        super(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(this);
    }
```
- 作用：给 `ServerPlayer` 一条**没有 netty 通道**的连接，**丢掉所有下行 I/O**（否则 `pendingActions` 无界泄漏），`getRemoteAddress()` 报回环（`:75-77`，为了生态里那些把 `SocketAddress` 裸强转成 `InetSocketAddress` 的代码）。
- 其他：`deliverOutboundTo(Consumer<Packet<?>>)`（`:87`）、`send(Packet<?>, ChannelFutureListener, boolean)`（`:94`）、`runOnceConnected(Consumer<Connection>)`（`:101`）、`isConnected()`（`:112`）、`tick()`（`:118`）、`disconnect(Component)` / `disconnect(DisconnectionDetails)`（`:124`/`:129`）、`handleDisconnection()`（`:134`）、`flushChannel()`（`:139`）、`setReadOnly()`（`:144`）。

```java
// API/entity/FakeClient.java:147-165, 211-227
public void onOutbound(Packet<?> packet)     // 平台挂点：每个下行包交来一次（主线程）
public void answer()                          // 每服务端 tick 一次：回执、击退、报"加载好了"
public void runCommand(Consumer<Component> output, Runnable command)   // :177
```

`onOutbound` 只认三类：`ClientboundPlayerPositionPacket`（记传送编号）、`LEVEL_CHUNKS_LOAD_START`（记"等客户端报加载完"）、`ClientboundSetEntityMotionPacket`（击退）；外加两种"对她说的话"（系统聊天、`msg_command_incoming` 私聊 → `Whispers`）。**明确不实现客户端物理**（`FakeClient:22-25`）。

---

# 2. 控制仲裁：谁拿身体，外部怎么接

## 2.1 唯一仲裁器：`CompanionBrain`

```java
// API/task/CompanionBrain.java:14-19（类注释原文）
 * 1. 反射     多个,按注册号(小的先)   等模型就晚了(摔落/换气/自卫/进食/脱困)
 * 2. 同步     0 或 1 个                回合挂着等它,有界短
 * 3. 当前任务 0 或 1 个                主人说什么就是什么
 * 4. 空闲姿态 多个                     没别的事可做时(说话时看着主人)
```

```java
// API/task/CompanionBrain.java:43-47, 71-76
private final List<Task> reflexes;      // = BrainChains.build()（全局注册的链）
private final List<Task> idlePoses;     // = List.of(new SpeakingLookChain())
private final FloatChain floating;      // 身体基本面：浮起来（不参与竞价）
this.reflexes = List.copyOf(BrainChains.build());
this.idlePoses = List.of(new com.dwinovo.numen.api.task.chain.SpeakingLookChain());
```

每 tick 的选择与抢占：

```java
// API/task/CompanionBrain.java:132-163（节选）
void tick(NumenPlayer companion) {
    body = companion;
    preparing.tick();
    floating.release(companion);
    Task winner = TaskSelector.select(reflexes, slotTask(sync, companion),
            slotTask(current, companion), idlePoses, companion);

    if (holder != null && holder != winner) {
        holder.stop(companion, Task.StopReason.PREEMPTED);
        letGo(companion);                       // ← 唯一的"换手清场"
    }
    holder = winner;
    ...
    floating.assist(companion);
```

```java
// API/task/CompanionBrain.java:94-101
/** 这具身体换了驱动者…旧驱动者按着的键一律松开——键盘全松,鼠标挖掘进度清零、右键放开 */
private void letGo(NumenPlayer companion) {
    companion.controls().releaseAll();
    companion.mouse().releaseAll();
}
```

`TaskSelector.select` 就是从上往下问"你能跑吗"（`API/task/TaskSelector.java:44-67`），**没有优先级数字、没有分数**。

`letGo` 的三个触发点：
1. 赢家变化（`CompanionBrain:140-143`）
2. 槽里的活被换掉（`TaskSlot.put` → `letGo.accept`，`API/task/TaskSlot.java:50-56`）
3. 身体离开世界（`finalizeActive`，`CompanionBrain:246-258`）

**没有第四个触发点。任务自己走到终态结算时不调 `letGo`**（`TaskSlot.settle`，`:146-155`）——所以任务必须自己收尾（NUMEN 内容任务普遍在 stop/末刻调 `controls().stop()`）。

`CompanionBrain` 由 `CompanionTickDispatcher` 按 UUID 持有并每刻驱动：

```java
// API/task/CompanionTickDispatcher.java:173, 198
CompanionBrain brain = brainFor(ap.getUUID());
...
brain.tick(ap);
```

## 2.2 直接写 `Controls` 会不会和仲裁器打架？——会，两种方向

| 场景 | 结果 |
|---|---|
| 你的控制器 `press(FORWARD)`，同时某个任务也持有身体 | 两者都写同一个 `EnumSet`；最后一个写的生效 → **每 tick 抖动**，身体原地抽搐 |
| 你的控制器按下 `FORWARD` 后停止调用，但赢家没变 | **按键一直按着**（没有"每 tick 清零"，赢家只在变化时 `letGo`）→ 泄漏进下一个任务的 tick |
| 任务拿到身体开始时 | **不会清你留下的键**（`Task.start()` 不带清场，`TaskSlot.put` 只在槽里原来有活时才 `letGo`） |
| 任一赢家变化 | 你的键和挖掘状态被 `letGo` 无条件清掉 |
| 你按着左键离开 | `mouse().digging()` 长期为真，`use()` 长期 `WAITING`（§1.6 残留） |

另外：`Controls` 内部是 `EnumSet`（`Controls:56`），**非线程安全**；从非主线程写是数据竞争，且 `apply` 在主线程读。

## 2.3 外部控制器"必须走的入口"

**入口 A（推荐，有身体语义）：占身体的槽，成为一个 `Task`**

```java
// 1) 定义记录类型（构造器是 protected，可子类化）
//    API/task/TaskRecord.java:96  protected TaskRecord(String toolName, String toolCallId, long deadlineGameTime)
//    API/task/TaskRecord.java:104 protected TaskRecord(ServerCall call, long deadlineGameTime)

// 2) 注册执行器（mod init；幂等，按 record 的具体类）
TaskFactory.register(StrataTaskRecord.class, (player, record) -> new StrataTask(player, record));
//    API/task/TaskFactory.java:49  public static <R extends TaskRecord<?>> Handle register(Class<R> type, Runner<R> runner)

// 3) 派活（两条路，按有界/无界选）
TaskDispatch.runSync(companion, record, reply);     // 有界短，调用挂着等；排在当前任务之上
TaskDispatch.setTask(companion, record, replay, refused, accepted);  // 无界，换掉当前任务
//    API/task/TaskDispatch.java:54 / :69
```

走这条路你会**自动获得**：`canRun` 休眠、抢占时 `stop(..., PREEMPTED)` 且状态保留、被换掉时 `stop(..., REPLACED)`、`deadline` 与 `freeze`、换手时 `letGo` 清场、结果信封。`Task` 的契约见 `API/task/Task.java:31-90`（`tick` 返终态=有界，永不返=常驻）。

通过插件门登记更完整（撤回时一起撤）：`NumenApi.taskRunner(Class<R>, TaskFactory.Runner<R>)`（`API/NumenApi.java:92-93`）。

**入口 B（不改 Java，纯脚本）：Lua 程序**

- 命令：`/numen drive <同伴> <Lua 程序>`（op 级，`NumenCommands:217-224`, `260-275`）→ `ServerPrograms.launch`。
- 工具：`lua`（`API/agent/tool/ScriptTool.java:25-27`，名字来自 `ScriptEngine.IN_USE.toolName()`，`script/src/main/java/com/dwinovo/numen/script/ScriptEngine.java:15,21`）——内脑、外脑都用同一个工具。
- 程序里的每个函数（`numen.move.walk` / `numen.work.dig` / `numen.fight.attack` / `numen.use.*` …）都由 `sdk.Dispatcher` 按返回类型落到 `TaskDispatch`。

**入口 C（只想要身体的生命周期，不抢控制）**

| 需求 | 入口 |
|---|---|
| 取/唤醒一具身体（找不到就 `bringBack`） | `OwnedBody.of(MinecraftServer, UUID ownerUuid, UUID entityUuid, Consumer<String> refuse)`（`API/network/OwnedBody.java:35`） |
| 玩家召唤 | `Companions.summonFor(ServerPlayer owner, String name, SummonSetup setup, Consumer<Summoned> then)`（`API/entity/Companions.java:114`） |
| 无玩家造/叫回身体 | `Companions.summon(MinecraftServer, UUID ownerUuid, String name, ServerLevel, Vec3, Consumer<Arrival<NumenPlayer>>)`（`:41`）、`Companions.bringBack(MinecraftServer, UUID)`（`:257`）、`Companions.respawn(...)`（`:236`） |
| 纯造身体（不建大脑） | `static void spawn(MinecraftServer server, UUID companionUuid, String name, UUID ownerUuid, ServerLevel level, Vec3 pos, BooleanSupplier stillWanted, Consumer<Arrivals.Arrival<NumenPlayer>> then)`（`API/entity/CompanionFactory.java:66-68`；`pos == null` 表示从 `.dat` 恢复坐标） |
| 确保有内脑 | `CompanionBrains.ensure(MinecraftServer, UUID)`（`API/brain/CompanionBrains.java:97`） |
| 叫停当前活 | `CompanionTickDispatcher.stopActive(NumenPlayer, TaskRecord.StopCause)`（`:255`）、`cancelFor(NumenPlayer)`（`:280`） |

**入口 D（紧急/兜底）：裸写端口**，只在"这具身体确定没有内脑任务"时用，且必须自己承担驱动者责任：
- 在 `ServerTickEvents.START_SERVER_TICK`（实体 tick 之前）写，与 `CompanionTickDispatcher` 同相位（见 `numen-api/fabric/.../NumenMod.java:38-43` 的注释）。
- 收尾务必 `body.controls().releaseAll(); body.mouse().releaseAll();`
- 注意**本能不看主人在不在，也不看模型**：`MLGChain / BreathChain / FleeChain / MobDefenseChain / UnstuckChain / FloatChain / SpeakingLookChain`（`NUMEN/task/reflex/NumenReflexes.java:55-59`，`CommonClass:48-51`）**在水里、摔落、有怪、卡住时会抢走身体**。平地、干燥、无怪、无掉落，是阶段 1 的稳妥场景。

---

# 3. MCP 接管 / 交还

## 3.1 组件与装配

```java
// API/mcp/server/ServerMcp.java:19-33
public static void start(MinecraftServer server) {
    McpMode.instance().bootstrap(Homes.of(server).server(), owner -> new ServerActuator(server, owner),
            new McpMode.Watch() {
                @Override public void connected(UUID owner) { tell(server, owner, "numen.brain.back_active"); }
                @Override public void gone(UUID owner)      { tell(server, owner, "numen.brain.quiet_fallback");
                                                              OwnerPresence.settle(server, owner); }
            });
}
```

调用点：`API/brain/ServerBrains.java:71`（`ServerLifecycle.onStarted` → `ServerBrains.start`），即**大脑所在的那一端启动时装**。

| 类 | 角色 |
|---|---|
| `ServerMcp` | 装载入口：把服务器家目录、手（`ServerActuator`）、通知口交给 `McpMode` |
| `McpMode` | **唯一状态源**：开关、端点、令牌、在场、限流、审计、渠道；`driving()` 是驾驶席闸门 |
| `McpChannels` | 渠道令牌的信箱（她的话 + 征询），`get_replies` 取 |
| `McpInstructions` | 外脑连上时读到的 `instructions`（≤4096 字符） |
| `ExternalHost` | `McpHost` 实现：**工具表 + 调用路由**（MCP 协议/传输/认人/限流/审计在 `mcp` 模块） |
| `ExternalHands` | 远端伸向同伴的手（接口，全部 `CompletableFuture`，任意线程可调） |
| `ServerActuator` | `ExternalHands` 的服务端实现：切到主线程操作进程内 `CompanionLoop` |
| `ExternalBrain` | 与传输无关的"正文"装配：程序回执 + 事件 + `<runtime_state>` |
| `GameWaits` | 标记"请求停在等游戏上"，`count()` 供 GameTest 同步 |
| `TokenCommands` | `/numen token create|list|revoke` |

## 3.2 如何开启（前置：token + 配置）

**前置 1：端点开关，默认关。**

```java
// MCP/server/McpConfig.java:28-34, 91-93
public record McpConfig(boolean enabled, String host, int port, int callTimeoutSeconds,
                        List<String> hiddenTools, Limits limits) {
    public static McpConfig disabledDefault() {
        return new McpConfig(false, LOOPBACK, 8765, 300, DEFAULT_HIDDEN, Limits.DEFAULT);
    }
```
- 配置文件：`config/numen/server/mcp_server.json`（`API/mcp/server/McpMode.java:166` `CONFIG_FILE`）。
- 字段：`enabled`、`host`（默认 `127.0.0.1`）、`port`（默认 `8765`）、`call_timeout_seconds`（默认 `300`）、`hidden_tools`、`limits{per_token_concurrent:8, per_token_per_minute:240, total_concurrent:64, total_per_minute:1200}`（`McpConfig:40-49`）。
- **专用服默认关，服主自己开**（`MCP/server/McpConfig.java:19`；`API/mcp/server/McpMode.java:161` 打日志）。
- 代码开关：`McpMode.setEnabled(boolean on)`（`:173`）、`applySettings(String host,int port,int callTimeoutSeconds,List<String> hiddenTools)`（`:194`）。
- 界面开关：设置页"大脑"面板 → 库种类 `mcp-server`（`API/brain/Libraries.java:93` `MCP_SERVER = "mcp-server"`），`PUT` 且 **只有管理员能改**（`Libraries:1064-1093`）。
- **不存在 `/numen mcp …` 命令**。`/numen` 树下与 MCP 相关的只有 `/numen token`（graft 在 `NumenCommands:214`）。

**前置 2：令牌（明文只显示一次）。**

```
/numen token create <brain|channel> [all|<同伴>] [<天数>]
/numen token list
/numen token revoke <编号>
```
`API/mcp/server/TokenCommands.java:45-66`（注册）、`:98-133`（签发，明文进点击复制事件）、`:29`（"令牌只认发它的人名下的同伴"）。

**前置 3：模型 key（只影响内脑；外脑用自己的模型）。** `LlmMind` 要求主人或服主的 provider 档案 + key（`API/brain/LlmMind.java:30-52`），服主 key 受 `ServerKeyQuota`（`server.json` 的 `dailyTokenLimit`）。

**端点**：`http://<host>:<port>/mcp`（`McpMode.endpoint():341`，路径常量 `MCP/server/McpEndpoint.java:37`）。处理链：`OriginGuard → BearerAuth → StrangerThrottle → StreamableHttp`（`McpEndpoint:79-80`）；会话按令牌归属，会话号失效回 404 让客户端重新 `initialize`。

## 3.3 接管：没有握手，"连着就是接管"

```java
// API/mcp/server/McpMode.java:278-282
public boolean driving(UUID owner, UUID companion) {
    McpPresence p = presence;
    return enabled && p != null && p.drives(owner, companion);
}
```

```java
// MCP/server/McpPresence.java:176-179
/** 这个对象的驾驶席被谁坐着:有连着的大脑令牌、其作用域管着它。 */
public boolean drives(UUID owner, UUID subject) {
    return brains(owner).stream().anyMatch(t -> t.scope().covers(subject));
}
```

"连着"的判据只在一处（`McpPresence.Entry.connected`，`:61-65`）：

```java
return inFlight > 0 || (!closed && now - lastSeen <= IDLE_MS);   // IDLE_MS = 120_000L
```

`McpInstructions` 对外脑明说（`API/mcp/server/McpInstructions.java:24-36`）：

> "…while you are connected its built-in AI stands aside, and even the owner's in-game chat reaches you (via get_events) instead of it. … **there is no take-control step**."

**内脑这一侧怎么让位**：`CompanionLoop` 把 `driving` 原样传给内核宿主端口（`API/brain/CompanionBrains.java:113`），内核**每次推进都现问**：

```java
// AG/loop/AgentLoop.java:688-700
public Hold hold() {
    if (dead)                  return Hold.DEAD;
    if (host.externallyDriven()) return Hold.EXTERNAL;
    if (!host.ownerPresent())  return Hold.AWAY;
    return stopped;
}
```
`externallyDriven()` → `CompanionLoop.Host.externallyDriven()`（`CompanionLoop:837-840`）→ `parts.driving().getAsBoolean()`。

**翻成接管的那一刻作废在飞的回合**：

```java
// API/brain/CompanionLoop.java:447-454
public void tick() {
    boolean driving = parts.driving().getAsBoolean();
    if (driving && !wasDriving) {
        loop.halt(HaltReason.EXTERNAL);      // 内脑的回复不再派工具、整理不再换历史
    }
    wasDriving = driving;
```
`halt` 同时会收掉外脑借用的那一个调用（`AgentLoop:623-664`，注释见 `:624-626`）。

## 3.4 交还：什么也不用调

- 外部客户端断开 / 会话结束 / 令牌作废 → `McpPresence.connected` 变假 → `driving` 变假 → `Hold.EXTERNAL` 消失 → **内核下一次推进自己恢复**（`CompanionLoop:448-449` 注释原文："交还不用做什么——停牌是现算的，内核下一次推进自己看得见"）。
- 断开有两种"到账"方式：客户端 `DELETE` 会话 → `ended(token, last=true)` → 在飞流一收场即算断开（`McpPresence:126-135`）；或空闲满 `IDLE_MS = 120s`（`:29`）。
- 交还时服务端会做两件收尾（`ServerMcp:27-31`）：给主人发 `numen.brain.quiet_fallback` 系统消息；`OwnerPresence.settle(server, owner)`——**如果主人人也不在游戏里，就按"他走了"收拾一次**（作废在飞回应、收掉她的程序，`OwnerPresence:45-54`）。
- `McpMode.tick()`（`:314-337`）每刻在主线程算"谁连着"的边沿，触发上面的通知。

## 3.5 接管期间，身体输入走哪条路

**外脑没有一条"直接写端口"的通道**：它只能调工具，工具在她自己的派发器里跑。

```
MCP tools/call
  → MCP/server/ServerMethods → API/mcp/server/ExternalHost.call(...)         ExternalHost:277-301
  → 工具名分派：控制工具 或 她的工具表（每个 schema 被注入必填 companion）  ExternalHost:95-139, 230-246
  → ExternalHands.invoke(companion, toolName, argsJson, progress)            ExternalHands:87-88
  → API/mcp/server/ServerActuator.invoke(...)  （server.execute 切主线程）    ServerActuator:176-209
  → CompanionLoop.runExternal(LlmToolCall, progress, done)                   CompanionLoop:520-535
  → AgentLoop.runAside(call, done)   （内脑闲着才收，同一个工具口）            AgentLoop:168-194, asideFree:197-199
  → CompanionToolPort / Dispatcher → (Lua 程序) → API 函数
  → TaskDispatch.runSync / setTask → Task.tick → controls()/look()/mouse()/hotbar()
  → NumenPlayer.tick → Physics.step
```

关键约束（原文，`ServerActuator:200-203`）：
> `"a call is already running for this companion, or its built-in brain is acting; wait for it to end"`

即：**同一时刻只有一条路在用工具口** —— 内脑有 run 时外脑调不进去，反之亦然。外脑的"进展"来自任务槽的新描述（`CompanionLoop.onCurrentTask`，`:581-586`）。

**外脑看到的正文**（`API/mcp/server/ExternalBrain.java`）：
- 程序回执：`ToolOutcome.modelText(result)`（内脑读的同一句，不含结构化数据），随后是这段时间的事件，最后是 `<runtime_state>`（`:45-48`, `:84-96`）。
- `get_events`：长轮询最长 50 秒（`MAX_WAIT_SECONDS = 50`，`:29`），会叫醒她的条目一到就整批返回；事件**取走即不再给**（`ExternalBrain:63-82`）。
- `guide`：内脑系统提示原文（`CompanionLoop.systemPrompt()`，`:309-312`）。

**外脑能用的工具**：
- 控制工具（`ExternalHost:101-138`）：`list_companions`、`create_companion`、`delete_companion`、`get_events`、`guide`、`say`。
- 她的工具表（`ExternalHands.tools()` = `CompanionBrains.toolsOf(server, owner).all()`，与内脑每轮发出去的是同一份）：`lua`、`skill`、`todo`、`memory` + Numen 内容工具 + 玩家自己接进来的 MCP 工具；`hidden_tools` 可以屏蔽。
- 渠道令牌（`role == CHANNEL`）只有四个：`list_companions`、`send`、`get_replies`、`answer_consent`（`ExternalHost:142-191`）。

## 3.6 用 API 触发接管与交还

| 目的 | 调用 |
|---|---|
| 起服 | `McpMode.instance().bootstrap(Home serverHome, Function<UUID,ExternalHands>, Watch)`（包私有，`McpMode:145`）——产品里由 `ServerMcp.start` 调 |
| 开/关端点 | `McpMode.instance().setEnabled(true/false)`（`:173`） |
| 改端点 | `applySettings(host, port, timeout, hiddenTools)`（`:194`） |
| 装手 | `new ServerActuator(MinecraftServer, UUID owner)`（`ServerActuator:47`） |
| 签发令牌（代码） | `McpTokens.issue(owner, role, scope, note, expiresInMs)`（`TokenCommands:120`） |
| 判断是否被接管 | `McpMode.instance().driving(owner, companion)` |
| 判断外脑是否连着 | `McpMode.instance().brainConnected(owner)`（`:285`） |
| 关服 | `McpMode.instance().shutdown()`（`:220`，由 `ServerBrains.stop` 调，`:114`） |

**注意**：`driving()` 是"现算"的，**没有 API 能强制把驾驶席交给/拿回内脑**——只能靠令牌连着/不连着。想强行拿回，最直接的是 `McpTokens.revoke(...)`（`/numen token revoke`），会话随即断开。

---

# 4. 内置大脑在服务端还是客户端

## 4.1 结论

**在服务端。** 1.21.11 这个提交里，Agent Loop（`AgentLoop` + `CompanionLoop`）完全跑在服务端主线程；客户端只是一个"看板 + 语音 + 输入"的瘦客户端。

## 4.2 证据（按强度排序）

**（1）类注释直说**：

```java
// API/brain/CompanionLoop.java:60-73
/**
 * 一只同伴的服务端大脑:循环内核 {@link AgentLoop} 的宿主,跑在服务端主线程上,用服主的模型档案想事。
 * ...
 * <p>她的一切只在这里:没有客户端的副本。主人下线时内脑待命({@link Hold#AWAY}),输入照收进收件箱,他回来再处理。
 * <p>线程:全部在服务端主线程上。模型回调经 {@link Parts#main} 切回来。
 */
```

**（2）接线只发生在服务端生命周期**：

```java
// API/brain/ServerBrains.java:45-49, 51-55, 73-79
public static void register() {
    ServerLifecycle.onStarted(ServerBrains::start);
    ServerLifecycle.onStopped(ServerBrains::stop);
    ServerLifecycle.onReloaded(ServerBrains::reload);
}
static void start(MinecraftServer server) {
    ...
    ModelServices.start(server);
    ...
    for (UUID companion : registry.all()) {
        CompanionBrains.ensure(server, companion);   // 名册上每只都有内脑
    }
}
```

**（3）每刻驱动挂在服务端 tick 上**：

```java
// numen-api/fabric/src/main/java/com/dwinovo/numen/api/NumenMod.java:38-43
net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.START_SERVER_TICK.register(
        com.dwinovo.numen.api.task.CompanionTickDispatcher::tick);
// → CompanionTickDispatcher:125  CompanionLoops.tick()   // 服务端大脑:停牌变化、熟度、推给主人的事件
```

**（4）模型调用在服务端、用服主的档案与 key**：`CompanionBrains.ensure` 传 `new LlmMind(ModelServices.of(server).providers(owner), owner, ModelServices.of(server).quota())`（`CompanionBrains:110`）；`LlmMind` 读 `ProviderLibrary` + `Keys`（`API/brain/LlmMind.java:20-52`）。客户端侧只有"我的档案"的**编辑界面**。

**（5）客户端源码集里没有循环**：`APIC/`（`numen-api/common/src/client/java/...`）的全部内容是 `chat/`、`command/`、`consent/`、`hud/`、`notify/`、`screen/`、`skin/`、`stt/`、`voice/`、`ui/`、`data/`、`platform/`——**没有任何 `brain/` 或 `loop/`**。语音合成/识别都在客户端（`APIC/client/voice/`、`APIC/client/stt/`），但"想什么、做什么"不在。

**（6）客户端在线与否只影响"推不推 feed"**：`Presence.hasClient(owner)` 只用于决定事件往哪推（`API/brain/CompanionLoops.java:67-71`, `:126-137` 动作栏兜底），不参与 `hold()`。

## 4.3 需要主人客户端在线吗？

**不需要"客户端"，但需要"在场"**。`OwnerPresence.present` 是三选一：

```java
// API/brain/OwnerPresence.java:28-31
public static boolean present(MinecraftServer server, UUID owner) {
    return server.getPlayerList().getPlayer(owner) != null || McpMode.instance().brainConnected(owner)
            || Visits.visiting(owner);
}
```

- 主人在游戏里（**用原版客户端即可，不需要装 Numen 客户端模组**）→ 内脑工作。
- 主人不在游戏里但外脑（MCP 大脑令牌）连着 → 内脑不工作（`EXTERNAL`），但"主人在场"成立，所以**不会**因为主人不在而 `AWAY`。
- 都没有 → `Hold.AWAY`：**不开轮、不调模型**，事件进收件箱（`AgentLoop:696-698`；`CompanionLoop:71`）。

**专用服务器上怎么工作**：
- 开服：`ServerBrains.start` 给名册上每只同伴建内脑（**身体不在世界也可以有大脑**）。
- 身体：**不会**在开服时自动进世界。只有①主人登录（`PlayerSessions.joined → Companions.scheduleRestoreFor`，`API/platform/PlayerSessions.java:39`；下一 tick `restorePending` → `respawnAllOwnedBy`，`Companions:326-328`, `:356-365`）、②有人召唤（`summonFor` 需要在线玩家；`Companions.summon`/`bringBack` 不需要）、③`OwnedBody.of` 触发 `bringBack`。
- 因此"专用服没人上线 + 没有外脑"时：**内脑存在但停牌（AWAY），身体也可能根本不在世界**。要让它在无人时也能干活，两条路：外脑连着（`brainConnected`），或把 `OwnerPresence` 的判据改掉（本地源码里没有配置项支持这个——**这是硬编码**）。

---

# 5. 服务端启动 / 召唤流程与配置目录

## 5.1 启动链（Fabric）

```
NumenMod.onInitialize()                                   numen-api/fabric/.../NumenMod.java:10
 ├─ NumenNetwork.register()                               :11
 ├─ CommandRegistrationCallback → NumenCommands.register(dispatcher)   :14-16  → /numen 整棵树
 ├─ ServerPlayConnectionEvents.JOIN/DISCONNECT → PlayerSessions         :18-28
 ├─ ALLOW_CHAT_MESSAGE → ChatRoutes.take                                :31-33
 ├─ ServerTickEvents.START_SERVER_TICK → CompanionTickDispatcher.tick   :42-43
 ├─ SERVER_STARTED → ServerLifecycle.fireStarted  ─┐                    :47-48
 ├─ SERVER_STOPPED → fireStopped                   ├→ ServerBrains.start/stop   :49-50
 ├─ END_DATA_PACK_RELOAD → fireReloaded           ─┘                    :52-53
 └─ CommonClass.init()                                                   :55
      ├─ ConfigMigrations.run(config/numen)       API/CommonClass.java:20
      ├─ registerTools()  → lua / skill / todo / memory                  :72-75
      ├─ registerApi()    → api / mc / permission / task / module        :84-96
      ├─ wireTaskMachine()→ 事件挂钩 + 本能名册                          :37-51
      └─ ServerBrains.register()                                         :26
```

`ServerBrains.start` 的关键顺序（`API/brain/ServerBrains.java:51-84`）：`LibraryHub.start` → `NoteBook.init` / `Modules.init` / `SkillRegistry.init` → `ModelServices.start` → `ServerSkins.start` → `McpClients.start` → **`ServerMcp.start`** → `Visits.start` → 逐只 `CompanionBrains.ensure`。

## 5.2 召唤：完整入口

**命令**（`/numen` 根只给"不是她的来源"，`NumenCommands:88-91`）：

```
/numen player summon <name>     # 召唤（同名幂等：已有就复用/叫醒）
/numen player despawn <name>    # 永久遣散
```

```java
// API/entity/NumenCommands.java:188-196
public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
    graft(dispatcher, Commands.literal("player")
            .then(Commands.literal("summon")
                    .then(Commands.argument("name", StringArgumentType.word())
                            .executes(ctx -> summon(ctx, StringArgumentType.getString(ctx, "name")))))
            ...
```

```java
// API/entity/NumenCommands.java:298-312
private static int summon(CommandContext<CommandSourceStack> ctx, String name) throws CommandSyntaxException {
    CommandSourceStack source = ctx.getSource();
    boolean accepted = Companions.summonFor(source.getPlayerOrException(), name, SummonSetup.NONE, summoned -> { ... });
    return accepted ? 1 : 0;
}
```

**权限/前置**：
- 不需要 op：`player` 节点没有 `.requires`，只有根的 `FOR_PLAYERS`（`NumenCommands:90-91`）。**唯一的 `requires` 是 `drive`（op/GameMaster）**（`:217`）。
- 必须**有在线玩家**（命令用 `getPlayerOrException()`）。
- 名字：`MojangSkins.validName`（3–16 位 `[A-Za-z0-9_]`），不能撞在线玩家/正在到达的身体（`Companions:114-136`）。
- 名额：`server.json` 的 `maxCompanions`（0 = 不限，`Companions:137-143`；`API/config/ServerSettings.java:72-75`）。
- `SummonSetup` 只影响"她到达时落下的三项库绑定 + 模式 + 皮肤"，命令与 MCP 都传 `SummonSetup.NONE`。

**API**（`API/entity/Companions.java`）：

| 签名 | 位置 | 需要在线玩家 |
|---|---|---|
| `static boolean summonFor(ServerPlayer owner, String name, SummonSetup setup, Consumer<Summoned> then)` | `:114` | 是（要 `ServerPlayer`） |
| `static void summon(MinecraftServer, UUID ownerUuid, String name, ServerLevel, Vec3 pos, Consumer<Arrival<NumenPlayer>> then)` | `:41` | **否** |
| `static boolean respawn(MinecraftServer, UUID companionUuid, Consumer<Arrival<NumenPlayer>> then)` | `:236` | 否 |
| `static boolean bringBack(MinecraftServer, UUID)` | `:257` | 否 |
| `static void respawnAllOwnedBy(MinecraftServer, UUID ownerUuid)` | `:356` | 否 |
| `static int dismissByName(MinecraftServer, UUID ownerUuid, String name)` | `:684` | 否 |
| `static void dismiss(MinecraftServer, NumenPlayer)` / `dismiss(server, ownerUuid, Collection<UUID>)` | `:624` / `:633` | 否 |
| `record Summoned(NumenPlayer body, Component problem)` | `:89` | — |

**op 调试入口**：`/numen drive <同伴> <Lua 程序>`（`NumenCommands:217-224`, `260-275`）→ `ServerPrograms.launch(her, "drive", program, CallObserver.NONE, receipt -> report(...))`，回执说给发令人。

## 5.3 配置与落盘目录

**唯一真源**：`API/home/Homes.java:19-29`（类注释三张表）+ `API/NumenPaths.java:26-28`。

| 位置 | 内容 |
|---|---|
| `config/numen/` | 根（`NumenPaths.config()` = `Services.platform().getConfigDir()/numen`） |
| `config/numen/server/` | 服主管的：`server.json`、`mcp_server.json`、`mcp_oauth.json`、`keys/`（服主钥匙串）、`skills/`、`persona/`、`modules/`、`provider/`、`voice/`、`skin/`、`cache/models-dev.json` |
| `config/numen/players/<uuid>/` | 玩家自己的：各库"我的"、他的钥匙串、`prefs.json` |
| `config/numen/client/` | 这台电脑的：界面偏好、语音/STT 的 key、`keys/` |
| `config/numen/skins/` | 皮肤 png（文件名就是皮肤名） |
| `<存档>/numen/companions/<uuid>/` | **她的家**：`chat.jsonl`、`inbox.jsonl`、`stats.json`、`goal.json`、`binding.json`、`schedules.json`、`memory/` |
| `<存档>/numen/players/<uuid>/` | 主人在这个世界里的东西（`conversations.json`） |

`Homes.of(server)` 现算这三处（`Homes:145-153`）；`Homes.serverHome()` 供模组构造期用（`:112-114`）。

**`config/numen/server/server.json`**（`API/config/ServerSettings.java:8-19, 100-107`）：

| 键 | 默认 | 含义 |
|---|---|---|
| `dailyTokenLimit` | `0` | 用**服主的 key** 时每人每天 token 上限，0 = 不限 |
| `maxCompanions` | `0` | 每人最多几只同伴，0 = 不限 |
| `hardRules` | `true` | 硬规则（别人的东西碰不得） |
| `unknownAsOther` | **专用服 `true`**，单机/局域网 `false` | 说不清是谁的方块按别人的算 |

**`config/numen/server/mcp_server.json`**：见 §3.2。

`/reload` 会重读库、钥匙串、服务器设置、接进来的 MCP 工具（`ServerBrains.reload`，`:90-95`），**不会**重读 `mcp_server.json`（那个由 `McpMode` 自己 `bootstrap`/`setEnabled` 时读写）。

---

# 6. Strata 阶段 1 验证脚本（不接 LLM）

## 6.1 先明确：不接 LLM 也能跑

- `/numen drive`（op）→ `ServerPrograms.launch`，**不经过大脑、不经过模型**。
- 裸写 `Controls` + `Physics.step` 在 `NumenPlayer.tick` 里，**同样不经过大脑**。
- 内脑存在但不"在场"时是 `Hold.AWAY`，不会来抢身体（但**本能会**，见 6.5）。

## 6.2 方案 A：只用命令（最快，5 分钟）

**准备**
1. Fabric 专用服（或 `runServer`），Java 21，装 **`numen-api`** 与本仓的 **`numen`** 两个模组（`numen-api` 提供身体端口与命令树，`numen` 提供 Lua API 与任务内容）。
2. `eula=true`，`server.properties` 里 `online-mode` 随意；把自己写进 `ops.json`（`drive` 要 op）。
3. 启动，看日志出现 `[numen-task] scheduler heartbeat online (first server tick)`（`CompanionTickDispatcher:113`）＝ 排程机器接上了。

**步骤**

```
# 1) 加入服务器（原版客户端即可，不需要 Numen 客户端模组）
# 2) 造一具身体
/numen player summon Stratatest
#    成功回：COMMAND_SUMMONED（带 UUID）

# 3) 一个只读动作：读她自己的身体状态
/numen drive Stratatest numen.status.self()
#    回执形如：Stratatest: ok · 1 call · …（含 health/pos/biome/手持…）

# 4) 一个真的会动身体的活：走到某处（后台任务，drive 等它收尾）
/numen drive Stratatest numen.move.walk({x=100, y=64, z=100})

# 5) 再看一次
/numen drive Stratatest numen.status.self()
```

**观察点**
- 聊天栏回执（`NumenCommands.report`，`:288-296`）。
- 她自己会走到目标；`/numen drive Stratatest numen.status.self()` 里的位置变了。
- 服务端日志有 `[numen-mcp]`/`[numen-task]` 但不该有 `[numen] 同伴 … tick 抛了异常`。

**如果 `numen.move.walk` 被权限层拦**：`hardRules` 默认开、`unknownAsOther` 在专用服默认开，挖别人方块会被问；平地上走不会碰方块。要做破坏性验证就 `/numen permission mode Stratatest bypass`（老名字，见 `NumenCommands:57` 附近的命令表）或改 `server.json`。

## 6.3 方案 B：从 Strata 自己的 mod 里造身体 + 裸驱动（最贴近"同体控制"验证）

> 这一步只验证"我能拿到她的身体端口并让它动"，不验证仲裁。

```java
// Strata，Fabric，server 侧
import com.dwinovo.numen.api.entity.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public final class StrataProbe {
    private static NumenPlayer body;
    private static int ticks;

    public static void install() {
        // 必须在实体 tick 之前：与本仓 ComnpanionTickDispatcher 同相位
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            if (body == null) {
                var level = server.overworld();
                UUID id = UUID.nameUUIDFromBytes("strata-probe".getBytes());
                // 低层入口：不需要在线玩家，也不建内脑
                CompanionFactory.spawn(server, id, "StrataProbe", /*ownerUuid*/ id, level,
                        level.getSharedSpawnPos().getCenter(), () -> true,
                        arrival -> { if (arrival.body() != null) body = arrival.body(); });
                return;
            }
            ticks++;
            if (ticks < 40) {
                body.controls().press(Controls.Key.FORWARD);   // 每 tick 重新按（幂等）
                body.look().steer(body.getYRot(), 0f);
            } else if (ticks == 40) {
                body.controls().releaseAll();                  // ← 收尾必须显式松
                body.mouse().releaseAll();                     // ← 否则 digging() 永远为真
            }
        });
    }
}
```

**判据**：她的坐标在 40 tick 内前进 ≥ 1.5 格（原版步行速度 0.1 格/刻左右，会被加速度和地面摩擦影响）；`releaseAll()` 之后坐标不再变。

**替代（有在线玩家时更省事）**：
```java
Companions.summonFor(ownerPlayer, "StrataProbe", SummonSetup.NONE, summoned -> { ... });
```
注意这条路会**顺手建内脑**（`Companions.summon` 的回调里 `CompanionBrains.ensure`，`:83`）。

## 6.4 方案 C：以"任务"身份驱动（唯一不会打架的方式）

```java
// 1) record
public final class StrataWalkRecord extends TaskRecord<Void> {
    public StrataWalkRecord(String toolCallId) {
        super("strata.walk", toolCallId, /*deadline*/ 200);   // 见 TaskRecord:96
    }
}
// 2) 执行器（mod init）
TaskFactory.register(StrataWalkRecord.class, (player, record) -> new Task() { ... tick() 里写 controls ... });
// 3) 派活
TaskDispatch.setTask(body, new StrataWalkRecord("strata-1"), null, refused -> {}, () -> {});
```

走这条路的收益：抢占时你会收到 `stop(body, PREEMPTED)` 且状态保留；被换掉时收到 `REPLACED`；身体没了收到 `BODY_GONE`；换手时仲裁器替你清键。

## 6.5 必须知道的三个坑

1. **本能不看模型**：`FloatChain`（水里浮起来）、`BreathChain`（憋气）、`MLGChain`（摔落）、`MobDefenseChain`（有敌对怪）、`FleeChain`、`UnstuckChain`（卡住）会在**任何**情况下抢身体（`CommonClass:48-51`，`NUMEN/task/reflex/NumenReflexes.java:55-59`）。阶段 1 用**平地、干燥、白天、无怪、无岩浆**的场地。
2. **`Companions.summon` 会建内脑，`CompanionFactory.spawn` 不会**。要"绝对干净的身体"用后者；要"以后还能被 AI 接手"用前者。
3. **`mouse().dig()` 必须每 tick 调**，且**必须 `release()`**。一次 `dig()` 只前进一 tick 的挖掘进度；中途松手（不调 dig）不会自动 ABORT，只有 `release()` 才会。

## 6.6 如果一定要走 MCP（阶段 2 的最小可行方案）

1. `config/numen/server/mcp_server.json` 设 `"enabled": true`（或开局后由管理员在设置页打开）。
2. 游戏里 `/numen token create brain all`，复制明文（只显示一次）。
3. 客户端 MCP 配置：URL `http://127.0.0.1:8765/mcp`，头 `Authorization: Bearer <明文>`。
4. 外脑先调 `guide(companion="<name>")`，再调 `lua(companion, code="numen.status.self()")`。
5. **第一次调用成功的那一刻，内脑就已被接管**（没有握手）；断开即交还。

---

# 7. 给 Strata 的落地清单（含风险）

| 事项 | 结论 |
|---|---|
| 想"同体控制"一具 Numen 身体 | 用 `CompanionFactory.spawn` / `Companions.summonFor` 造；`OwnedBody.of` 取/唤醒 |
| 想每 tick 按键 | **不要裸写 `Controls`**；用 `TaskDispatch` + 自己的 `Task`，或写 Lua 交给 `/numen drive` |
| 必须裸写时 | 在 `START_SERVER_TICK`；每 tick 重按（幂等）；收尾 `controls().releaseAll()` + `mouse().releaseAll()`；场景要平地/无水/无怪 |
| 想读状态 | 坐标/朝向/血量 → `NumenPlayer`；背包/效果 → `RequestStatePayload.snapshot` → `BodySnapshot`；"她在干什么" → `CompanionTickDispatcher.currentTaskFor` |
| 想让她自己会思考 | 需要"主人在场"：玩家在线 / 外脑连着 / 渠道来访；否则 `Hold.AWAY` |
| 想换掉内脑 | 开 MCP 端点 + 签 `brain` 令牌 + 客户端连上；断开即交还 |
| 线程 | 一切身体端口只在**服务端主线程**；`Controls` 的 `EnumSet` 非线程安全 |
| 权限层 | 挖/放/打/用都会过权限层（`Mouse.intents/refusal`），`Refusal.Asks` 需要主人答复（`/numen consent`） |
| 已知文档滞后 | `isLocalPlayer` → 实际是 `isClientAuthoritative()`（`NumenPlayer:447`）；`TaskRecord` 注释提到已改名的 `CompanionTaskFactory` / `CompanionTask`（现为 `TaskFactory` / `Task`） |

---

# 8. 附：本文引用的关键文件一览

| 文件 | 主题 |
|---|---|
| `API/entity/NumenPlayer.java` | 身体、端口持有、tick、owner、权限 |
| `API/entity/Controls.java` / `Physics.java` | 键盘与每刻物理步进 |
| `API/entity/Look.java` / `Neck.java` / `Sight.java` / `Reach.java` | 视角与视线几何 |
| `API/entity/Mouse.java` / `Hotbar.java` / `DigTime.java` | 鼠标动作、切格、挖掘时长 |
| `API/entity/ClientPackets.java` / `FakeClient.java` / `FakeConnection.java` | 代发客户端包与握手 |
| `API/entity/BodyAction.java` / `BodyDelta.java` / `Belongings.java` / `Stacks.java` | 回执与身体差分 |
| `API/entity/NumenCommands.java` / `Companions.java` | 命令树与召唤生命周期 |
| `API/task/CompanionBrain.java` / `TaskSelector.java` / `TaskSlot.java` / `TaskDispatch.java` / `TaskFactory.java` / `Task.java` | **仲裁**与派活入口 |
| `API/brain/CompanionLoop.java` / `CompanionLoops.java` / `CompanionBrains.java` / `ServerBrains.java` / `OwnerPresence.java` / `LlmMind.java` | 服务端大脑 |
| `API/mcp/server/*` | MCP 接管面 |
| `MCP/server/McpPresence.java` / `McpConfig.java` / `McpEndpoint.java` | "连着"的判据、配置、端点 |
| `AG/loop/AgentLoop.java` | `Hold` 合成、`runAside`、`halt` |
| `API/home/Homes.java` / `API/NumenPaths.java` / `API/config/ServerSettings.java` | 落盘位置与配置项 |
| `PATH/body/Body.java` / `PATH/plan/BodySnapshot.java` / `PATH/api/Snapshots.java` | 寻路的身体端口（Strata 可照抄的最小端口形状） |
| `numen-api/fabric/.../NumenMod.java` / `API/CommonClass.java` | 启动接线 |
| `GT/TaskControlGameTests.java:262-291` | "换驱动者必须从干净身体开始"的现成断言（可当验收模板） |
