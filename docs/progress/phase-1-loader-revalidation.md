# 阶段1 Loader 回归与 VexBot 同服启动记录

日期：2026-11-29（Asia/Shanghai）  
状态：**Loader 回归通过；同体战术功能尚未接入**

这份记录补充原始阶段1 验收。原始验收服使用 Loader 0.18.1，不能加载 VexBot 3.2.5。本轮不改动 Numen 源码提交，通过构建参数把 Numen Fabric 制品重建为 Loader 0.19.3，再把 VexBot 放进同一个开发服务器验证加载关系。

## 1. 构建输入

- Minecraft 1.21.11
- Fabric Loader 0.19.3
- Fabric API 0.139.5+1.21.11
- Java 21
- Numen `1.21.11@977ca0e5c1beaa5e83dc3409c22739e466b6dfec`
- VexBot `3.2.5+mc1.21.11`，Modrinth version id `jP9cCbJI`
- Strata 当前生产 remap jar，包含阶段2的身体端口和调度型 `strata.probe.use` 任务；开发服务器实际使用对应的 `build/devlibs/strata-0.1.0-dev.jar`

Numen 使用的关键命令如下：

```powershell
cd C:\Users\buckx\Desktop\minecraft-numen-audit
.\gradlew.bat :store:publish :ai:publish :script:publish :agent:publish :permission:publish :lua:publish :mcp:publish :ui:publish :numen-api:common:publish :numen-api:fabric:publish :numen:common:publish :numen:fabric:publish `
  --project-prop fabric_loader_version=0.19.3 `
  --project-prop local_maven_url=C:/Users/buckx/Desktop/Strata/.numen-maven-0193 `
  --no-daemon --console=plain
```

Numen Fabric jar 的 `fabric.mod.json` 已复核为 `fabricloader >=0.19.3`。构建产物和 SHA-256 见 [build-lock.md](../build-lock.md)。

## 2. 同服启动

服务器加载清单中同时出现：

```text
fabricloader 0.19.3
numen 0.1.5
numen_api 0.1.5
strata 0.1.0
vexbot 3.2.5+mc1.21.11
  org_jcodec_jcodec 0.2.5
  org_jcodec_jcodec-javase 0.2.5
```

关键启动日志：

```text
Loading Minecraft 1.21.11 with Fabric Loader 0.19.3
(vexbot) VexBot initialized (Fabric).
(Numen) Numen mod initialised on Fabric.
(Strata) [strata] initializing; registering the Numen plugin namespace 'strata'
(Strata) [strata] Numen gate opened; registering the Phase 1 capability surface
(numen-task) scheduler heartbeat online (first server tick)
```

服务器使用 `25590`，RCON 使用 `25591`。VexBot 设置文件预置为：

```json
{"global":{"statsOn":false},"teams":{}}
```

控制台验证结果：

```text
/vexbot settings stats -> global stats = off
/vexbot version       -> Version: 3.2.5+mc1.21.11
/vexbot list          -> No bots active.
```

启动期间没有出现 VexBot mixin 致命错误，Numen、Strata 和 VexBot 在同一服务端完成初始化。Minecraft 离线测试环境仍会产生 Yggdrasil 公钥请求超时，这来自离线模式的认证线程，不是模组加载失败。

Numen 的 `runServer` 是开发运行配置，因此必须放入 Strata dev jar。生产 remap jar 用于最终独立服务端，不能直接当作 Numen 的开发 mods 输入。

## 3. 这次回归证明的范围

已证明 Loader 0.19.3 可以让 Numen、Strata 和 VexBot 同服加载，VexBot 的设置命令可用，遥测处于关闭状态。没有生成 VexBot 独立 Bot，也没有把 `BotPlayer` 当作 Strata 身体。

尚未证明 VexBot 的战斗控制器可以附着到 Numen 身体。静态 API 审计显示 VexBot 公开接口只接受它自己的 Bot 管理模型，下一阶段采用 Strata 自己的战术后端，通过 Numen 的 `BodyPort` 控制唯一身体。VexBot 保留为固定版本的行为基准和算法来源。

下一步入口见 [阶段3计划](./phase-3-plan.md)。
