# 阶段2 计划：Numen 身体端口

状态：待开工（阶段1 已完成，见 [phase-1.md](./phase-1.md)）。  
对应计划：[development-plan.md](../development-plan.md) 阶段2。

## 目标

实现 Strata 自己的身体端口与动作停止语义。先不接 Vex 算法，用 Numen 原生任务验证移动、视角、攻击、使用物品、快捷栏、取消、抢占、恢复和权限拒绝。

**退出条件**：所有动作都走同一端口，且 GameTest 能证明停止和抢占不会留下按键、挖掘、使用物品或库存状态。

## 设计草案

### 1. 端口接口（`com.strata.body`）

```java
public interface BodyPort {
    void move(MoveIntent intent);          // 前后左右/跳/潜行/疾跑，每 tick 重写
    void lookAt(Vec3 point);
    StrikeResult attack(Entity target);   // 过 Numen 权限层
    StrikeResult dig(BlockPos pos);
    UseResult use();                      // 物品/方块/实体
    void selectHotbar(int slot);
    void stopAll();                       // 松键盘、松鼠标、停挖掘、停使用
    BodyFacts snapshot();                 // 只读：位置、朝向、生命、背包、当前目标
}
```

- 实现 `NumenBodyPort` 包装 `NumenPlayer.controls()/look()/mouse()/hotbar()`；所有方法断言服务端主线程。
- 破坏/放置/攻击/交互一律走 `Mouse`，从而自动过 Numen 权限层；`Controls`/`Look` 只用于移动与视角。
- `stopAll()` 语义：`controls().releaseAll()` + `mouse().releaseAll()` + `mouse().stopUse()` + 停止挖掘状态；返回结构化结果（是否清理过挖掘、是否在使用物品）。
- 结构化失败：`Refusal.Denied/Asks/Server` → 端口返回 `denied(code, reason)`/`needsConsent(...)`，任务据此转 `FAILED`，不吞错。

### 2. 任务基类

- `StrataTask implements Task`：统一 `stop()` → `port.stopAll()`；`result()` 必须非空；可选 `canRun` 钩子用于休眠。
- 阶段1 的 `ProbeTask` 改为使用 `BodyPort`，作为端口的第一位使用者。
- 预留 `StrataReflex`（阶段3）同样走端口。

### 3. 测试

1. **纯 JVM 单测**：端口状态机（MockBackend 记录按键/鼠标调用），覆盖重复 stop、stop 后 no-op、onTerminal 清理。
2. **GameTest**（Strata 自带 `src/gametest` + `fabric-gametest` 入口）：
   - 任务按 FORWARD 两 tick 后取消 → `controls().held(FORWARD)==false`，位置不再变化。
   - 任务 `dig()` 后取消 → `mouse().digging()==false`，无未完成的挖掘包。
   - 任务 `use()` 后取消 → `player.isUsingItem()==false`。
   - 快捷栏切换后取消/结束 → 快捷栏与库存内容不变（只变选中槽）。
   - 反射抢占：注册一条临时反射链抢身体两 tick，断言任务只收到一次 `PREEMPTED`、没有结算、恢复后继续 `tick`。
   - 权限：世界规则设为 deny/ask，断言 `dig/attack/use` 返回拒绝而不是真的动手。
3. **运行方式**：优先在 Numen 的 `:numen:fabric:runGameTestServer` 里加载 Strata 的 gametest jar（dev jar 放 run 目录 mods）；若入口冲突，则改用服务端脚本 + 命令驱动，并把 GameTest 缺口写进文档。

## 已知前置/风险

- VexBot 与本阶段无关；阶段3 前必须先解决两个前置：
  1. 许可：没有作者书面授权前不能移植 VexBot 代码（见 [VexBot 审计](../research/2026-11-29-vexbot-pin-audit.md)）。
  2. Loader：VexBot 要求 `fabricloader >= 0.19.3`，Numen 1.21.11 锁定 `0.18.1`；需决定升级并回归，或让 VexBot 独立跑基准服。
- 身体端口阶段1 已用 `Controls`/`Look` 验证过基本移动；本阶段重点是「停止/抢占不残留」的证明。
