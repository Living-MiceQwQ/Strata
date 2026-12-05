# Strata

运行在 Minecraft Java Edition 里的自主 Agent：上层由 LLM 负责目标、记忆与任务规划，下层用确定性的战术后端处理战斗与高频身体动作。

首发基线：**Minecraft 1.21.11 + Fabric + Java 21**。Agent 身体使用 Numen 的服务端 `NumenPlayer`，由 Numen 的身体调度器统一仲裁控制权；Strata 以 Numen 插件形态接入，不重复实现身体和 Agent Loop。

## 当前进度

- 阶段0（研究与决策冻结）：已完成——调研、术语表、4 份 ADR、版本锁定、能力矩阵、许可记录。
- 阶段1（兼容性骨架）：已完成——Strata 工程、固定提交的 Numen 制品、自定义任务/事件/API 组、服务端验证（身体生成、任务执行、MCP 接管与交还后内脑恢复）。证据：[docs/progress/phase-1.md](docs/progress/phase-1.md)。
- 阶段2（Numen 身体端口）：**已完成**——统一端口、停止语义、11 项单测、真实服务器验收 12/12（`tools/verify_phase2.py`）。GameTest 因 1.21.11 工具链不可用，经用户确认以真实验收替代。证据：[docs/progress/phase-2.md](docs/progress/phase-2.md)。
- 阶段3（同体战术后端与能力归属）：**已完成**——同体近战、`DENIED`、`NEEDS_CONSENT`、任务恢复、20 Agent tick 采样和唯一控制器矩阵均已验证。证据：[docs/progress/phase-3-capability-ownership.md](docs/progress/phase-3-capability-ownership.md)。
- 阶段4（能力重叠与调度验证）：**已完成**——战斗、逃跑、导航、采集、生存反射和权限边界已经通过实服与源代码审计。证据：[docs/progress/phase-4-scheduling.md](docs/progress/phase-4-scheduling.md)。
- 阶段5（生存纵向切片与 Vex 战术能力）：**已完成**——采集、合成、导航、战斗、撤退、死亡恢复以及同体盾牌、治疗、远程和响应式 PvP。证据：[docs/progress/phase-5-survival.md](docs/progress/phase-5-survival.md)。

## 文档

| 文档 | 内容 |
| --- | --- |
| [docs/development-plan.md](docs/development-plan.md) | 正式开发准备路线：边界、阶段、验收门槛 |
| [docs/roadmap.md](docs/roadmap.md) | 路线概览 |
| [docs/build-lock.md](docs/build-lock.md) | 构建锁定：版本、坐标、SHA-256、网络绕行 |
| [docs/progress/phase-1.md](docs/progress/phase-1.md) | 阶段1 完成记录与验证证据 |
| [docs/progress/phase-2.md](docs/progress/phase-2.md) | 阶段2 完成记录与真实验收证据 |
| [docs/progress/phase-3-acceptance.md](docs/progress/phase-3-acceptance.md) | 阶段3同体近战、权限熔断和半径边界实服证据 |
| [docs/progress/phase-4-scheduling.md](docs/progress/phase-4-scheduling.md) | 阶段4能力重叠、调度互斥和性能验证 |
| [docs/progress/phase-5-survival.md](docs/progress/phase-5-survival.md) | 阶段5生存纵向切片和 Vex 同体战术能力 |
| [docs/capability-ownership.md](docs/capability-ownership.md) | 能力归属矩阵 |
| [docs/research/](docs/research/) | 生态调研、Numen 插件/身体端口契约、VexBot 版本审计 |
| [GLOSSARY.md](GLOSSARY.md) | 术语表 |
| [docs/adr/](docs/adr/) | 架构决策记录 |

## 构建

双击 [start-strata-test.bat](C:/Users/buckx/Desktop/Strata/start-strata-test.bat) 可以启动当前测试服。脚本会把开发制品复制到相邻的 Numen 1.21.11、Fabric Loader 0.19.3 和 VexBot 测试环境，并在 `127.0.0.1:25590` 监听。

```powershell
# 1. 发布固定提交的 Numen 制品到本地 maven（详见 docs/build-lock.md）
#    本机访问不了 maven.neoforged.net 时，先起本地中继：
python tools/neoforged_proxy.py 8099
cd ../minecraft-numen-audit
.\gradlew.bat :store:publish :ai:publish :script:publish :agent:publish :permission:publish `
  :lua:publish :mcp:publish :ui:publish :numen-api:common:publish :numen-api:fabric:publish `
  :numen:common:publish :numen:fabric:publish `
  --project-prop fabric_loader_version=0.19.3 `
  --project-prop local_maven_url=C:/Users/buckx/Desktop/Strata/.numen-maven-0193 `
  --init-script C:/Users/buckx/Desktop/Strata/tools/gradle/neoforged-mirror.init.gradle `
  --no-daemon --console=plain

# 2. 构建 Strata
cd ../Strata
.\gradlew.bat build
```

## 验证

- `./gradlew test`：16 项纯 JVM 单测（端口停止顺序、幂等、线程断言、任务停止释放、结果非空和 Vex 战术模式门槛）。
- `python tools/verify_phase2.py --log <server-log>`：对运行中的服务器做阶段2 端到端验收（移动停止、挖掘停止、权限 deny/ask、库存不变），需服务器 RCON 25591。
- `python tools/verify_phase3_live.py`：对运行中的 Numen 实服验收战斗抢占、原任务保留和 20 Agent tick 采样。
- `python tools/verify_phase3.py --log <server-log>`：检查阶段3启动、目标半径、成功交还和权限熔断日志。
- `python tools/verify_phase5.py --log-root <numen-log-dir> --require-live`：检查阶段5源码契约、死亡恢复、盾牌、远程和 PvP 实服日志。
- `python tools/verify_phase1.py`：自起专用服务器 + 无头主人客户端 + 探针任务。
- `python tools/attach_and_probe.py <server-log>`：对已运行服务端做探针。
- `python tools/mcp_probe.py --token <token> --companion <name>`：MCP 接管/交还。
- `python tools/mock_llm.py 8899`：无真实 key 时验证内脑的确定性桩模型。

## 许可

Strata 自身以 LGPL-3.0-only 发布（待最终确认）。运行期依赖 Numen（LGPL-3.0-only）。VexBot 固定版本同时作为行为基准和 MIT 算法来源，作者澄清与网页元数据差异见 [docs/build-lock.md](docs/build-lock.md)。
