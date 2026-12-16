# Minecraft MCP bridge

运行环境为 Node.js 20+。从仓库根目录使用 Gradle 任务，或在此目录直接使用锁定的 npm 依赖。

```sh
npm ci --ignore-scripts
npm run lint
npm run build
npm run check:tools
node dist/cli.js mcp --no-discover
```

通过 `MC_MCP_PORT` 选择客户端。`node scripts/check-tools.mjs --runtime` 检查连接、游戏刻更新和 PNG。`MC_MCP_AGENT_JAR` 指向启动代理。`MC_MCP_HOME` 可为内置启动器指定独立缓存目录。

`live_control` 提供游戏帧和控件列表、限时动作队列和取消操作。`gui_control`、`player_control`、`entity_control`、`block_control` 返回结构化结果。完整清单以 MCP 的 `tools/list` 为准。

项目接入与已知限制见[独立仓库说明](../../README.md)及[消费方分发](../../CONSUMER_DISTRIBUTION.md)。
