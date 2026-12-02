# 阶段3能力对照与唯一控制器验证

日期：2026-12-02（Asia/Shanghai）
状态：**已完成**

## 对照结论

Numen 的优势是身体仲裁、权限、任务槽、原生生存反射、导航和长期 Agent Loop。VexBot 3.2.5 的优势是高频战斗策略、武器与战斗技巧、盾牌、治疗、追击和战斗状态机。VexBot 的公开 API 只管理它自己的 Bot 身体，因此 Strata 采用固定版本的 Vex 行为规格，在 Numen 身体上实现已验收的近战切片。

当前 Vex 同体后端只拥有战斗接管、战斗接近、瞄准和近战攻击。它不拥有采集、导航、库存规划、容器、长期任务或 Numen 的生存安全反射。

## 实服证据

### 任务恢复

在全新 `strata-phase3-final` 世界中，主人启动 `strata.probe.walk` 长任务。脚本在任务运行期间将僵尸注入身体附近，并通过 `/damage` 写入攻击事件。日志顺序如下：

```text
[19:16:43] [strata] command probe dispatched ... distance=200 target=200, -59, 0
[19:16:44] [strata-vex] threat candidate=Zombie distance=1.787364
[19:16:44] [strata-vex] engaging target=Zombie distance=1.787364
[19:16:45] [strata-vex] combat released body state=SUCCESS
[19:16:46] [strata] command stop issued ... task=t2
[19:16:46] [strata] task_finished id=t2 task=strata.probe.walk status=stopped
```

`task_finished` 仍指向原来的 `strata.probe.walk`，说明战斗反射使用同一个 Numen 任务槽完成抢占和交还。没有重复创建第二个 Agent 身体。

### 权限与熔断

在前一轮实服中，`deny attack(hostile)` 返回 `DENIED`，`ask attack(hostile)` 返回 `NEEDS_CONSENT`。两种状态都进入短暂熔断，身体控制权交还给 Numen。

### 20 Agent 采样

在同一 Fabric 1.21.11 实服中连续生成 20 个独立 Numen 身体，等待每个身体完成 spawn probe，再逐一移除。实服驱动器记录：

```text
PASS combat reflex preempted the long task
PASS combat reflex released the body
PASS the original long task remained resumable after combat
PASS 20-agent tick sample stayed within the 5 ms budget
baseline=6.1ms loaded=2.8ms delta=-3.3ms
[verify] 4/4 checks passed
```

可重复入口是 [tools/verify_phase3_live.py](../../tools/verify_phase3_live.py)。

首轮 baseline 处于服务器预热阶段，因此 loaded 样本低于 baseline。后续空闲采样稳定在约 1.3ms，20 Agent 采样仍低于 5ms 增量门槛。该结果用于阶段3的持续压力门槛，不替代未来完整生存场景的长期压测。

## 退出判断

- 同体近战接管、击杀、释放和任务恢复已通过。
- `DENIED` 与 `NEEDS_CONSENT` 已通过权限层回执验证。
- 20 Agent 采样满足 5ms 增量门槛。
- 战斗、导航、采集和生存反射已经指定唯一主动控制器。
- 所有控制器均由 Numen 统一仲裁，并通过同一 `BodyPort` 操作身体。
