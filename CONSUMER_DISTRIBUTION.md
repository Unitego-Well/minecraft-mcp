# 消费方分发

在独立仓库根目录运行 `./gradlew jar agentJar checkBridge probeBridge packageConsumerBridge`，也可使用 `Minecraft MCP Distribution` 运行配置生成产物。Windows 使用 `gradlew.bat`。

| 文件 | 用途 |
| --- | --- |
| `build/libs/minecraft-mcp-0.4.0.jar` | NeoForge 26.1.2 客户端模组 |
| `build/libs/minecraft-mcp-0.4.0-agent.jar` | Java 25 启动代理，通过游戏 JVM 参数 `-javaagent:绝对路径` 加载 |
| `build/consumer-bridge/dist/cli.js` | Node.js 20+ 的自包含 stdio 入口，可单独复制成 `minecraft-mcp.mjs` |

选择一个游戏端 JAR，配对使用同版本的桥。模组保留 `mcpmod`、`McpExtensionRegistry` 和原有编辑器渲染目标注册接口。既有消费方可以继续按版本固定 JAR 与桥。记录来源版本和 SHA-256，保留许可证。每个实例使用自己的运行目录、存档和 `MC_MCP_PORT`。

原先合并在同一个桥中的特效工具已移到 [Photon MCP](https://github.com/Unitego-Well/photon-mcp)。旧游戏端提供特效扩展时，给独立光子桥单独传递旧实例的 `MC_MCP_PORT`。原生 Photon 适配器使用 `PHOTON_MCP_PORT`。两种桥可以同时注册。光子截图工具名为 `photon_screenshot` 和 `photon_screenshot_to_file`。

使用 `get_minecraft_status` 核对连接，随后调用 `live_control` 的 `observe` 并请求图像，即可验证正在运行的实例。完整参数和应用示例见[项目说明](README.md)。
