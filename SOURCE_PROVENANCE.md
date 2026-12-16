# 来源和许可

Minecraft MCP 的通用 Java 实现、启动器、桥和图标源自 [langyo/minecraft-mod-mcp](https://github.com/langyo/minecraft-mod-mcp)，导入基线为 `50e059dccb09a9e23b91833ffdbf42efd97fa6e6`。保留原作者 langyo 的版权和 [MIT](LICENSE-MIT)、[Apache-2.0](LICENSE-APACHE)、[CC0](LICENSE-CC0) 许可文本。模组元数据使用 MIT。

`ScreenshotHelper` 的异步游戏帧回读和区域裁剪参考 [spawner1145/photon2mcp](https://github.com/spawner1145/photon2mcp) 的 `editor/ScreenshotService.java`，来源提交为 `7b57fb4c3956526396d88b5d8eec13c2141c21d8`，许可证为 Apache-2.0。本仓库按 Minecraft 26.1.2 的原生渲染目标、异步回调和界面缩放进行了适配。

Unitego-Well 维护的版本加入了独立构建、固定端口、实例身份校验、游戏内输入、结构化控制、按客户端刻调度、JVM 启动代理和独立发行的 stdio 入口。特效专用工具和探针在 [Photon MCP](https://github.com/Unitego-Well/photon-mcp) 中维护。

构建使用 NeoForge ModDevGradle 和 Gradle wrapper。Minecraft 客户端、游戏资源和账户信息由各自的运行环境提供。
