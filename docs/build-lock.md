# 构建与依赖锁定

使用 Java 21。Gradle Wrapper 固定为 9.7.1，Loom 使用 1.17.21。Minecraft 1.21.11 对应 Fabric Loader 0.19.3 和 Fabric API `0.139.5+1.21.11`。

```sh
./gradlew build
```

Windows 使用 `gradlew.bat build`。构建产物位于 `build/libs/`。`strata-0.2.0.jar` 是经过 Loom 重映射的安装包，`-sources.jar` 用于阅读源码，`build/devlibs/` 用于开发环境。

| 依赖 | 锁定来源 |
| --- | --- |
| Numen API | `com.dwinovo.numen:numen-api-common-1.21.11:0.1.5:api` · [numen-maven 提交](https://github.com/Dwinovo/numen-maven/tree/021f39e889f697aaad79f1229c87d6d5b20dd8f0) |
| Numen 运行时 | `numen-fabric-1.21.11-0.1.5.jar` · [上游发布](https://github.com/Dwinovo/minecraft-numen/releases/tag/v0.1.5-1.21.11-beta) |
| VexBot | `maven.modrinth:vexbot:k9luRQEr` · [Modrinth 发布记录](https://api.modrinth.com/v2/version/k9luRQEr) |

Numen API 和 Strata 适配层用到的 Numen Fabric 构件默认从上游公开 Maven 仓库解析。已有本地 Maven 缓存的开发者可用 `-Pnumen_maven_url=<仓库绝对路径>` 覆盖。版本锁定由 `gradle.properties` 维护。

`gradlew test` 运行 JVM 单测。使用 `tools/verify_phase3.py --log <服务端日志>` 可检查 Fabric、VexBot、同体战斗启动和任务交还。仓库中的 `start-strata-test.bat` 用于带同级 `minecraft-numen-audit` 源码检出的 Windows 开发环境。

## 第三方依赖

Strata 通过运行时模组依赖使用 Numen、VexBot 和 Fabric API。它们各自的分发和许可见上游项目。 [Numen 许可证](https://github.com/Dwinovo/minecraft-numen/blob/v0.1.5-1.21.11-beta/LICENSE) · [VexBot](https://modrinth.com/plugin/vexbot) · [Fabric API 许可证](https://github.com/FabricMC/fabric/blob/1.21.11/LICENSE)
