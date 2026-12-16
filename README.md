# Minecraft MCP

用标准 MCP 客户端查看并操控 Minecraft Java 版 26.1.2。可以读取游戏帧、界面控件、玩家、物品栏、实体和方块，按客户端游戏刻编排操作。桥使用 Node.js 20+ 和 stdio，游戏端使用 Java 25。光子创作工具单独发布在 [Photon MCP](https://github.com/Unitego-Well/photon-mcp)。

## 快速使用

从 [Releases](https://github.com/Unitego-Well/minecraft-mcp/releases/latest) 下载 `minecraft-mcp.mjs`，按运行方式选一个 JAR。每个客户端实例使用独立游戏目录和端口。

| 运行方式 | 游戏端接入 | 适用环境 |
| --- | --- | --- |
| 启动代理 | 给游戏 JVM 添加 `-javaagent:/absolute/path/minecraft-mcp-0.4.0-agent.jar` 和 `-Dmcp.port=19876` | 原版 26.1.2，项目可以完全没有模组 |
| NeoForge 模组 | 将 `minecraft-mcp-0.4.0.jar` 放在测试实例的 `mods` 目录，指定 `-Dmcp.port=19876` | 26.1.2，构建基线 NeoForge 26.1.2.100 |

启动代理通过 `premain` 在 JVM 启动时加载。把参数加在游戏主类之前；已有游戏进程需要在下次启动时带上参数。代理默认隐藏该 JVM 的 GLFW 游戏窗口；手工管理的可见客户端可显式使用 `-Dmcp.hidden=false`。普通模组模式沿用项目自己的启动和窗口设置。

下面的配置适用于支持 `mcpServers` 的客户端。把示例路径换成本机绝对路径。`MC_MCP_AGENT_JAR` 供 `launch_minecraft` 使用，连接已启动的游戏只需要桥和端口。Windows 路径也可使用正斜杠。

```json
{
  "mcpServers": {
    "minecraft": {
      "command": "node",
      "args": ["/absolute/path/minecraft-mcp.mjs", "mcp", "--no-discover"],
      "env": {
        "MC_MCP_PORT": "19876",
        "MC_MCP_AGENT_JAR": "/absolute/path/minecraft-mcp-0.4.0-agent.jar",
        "MC_MCP_HOME": "/absolute/path/mcp-test-client"
      }
    }
  }
}
```

`MC_MCP_HOME` 为内置启动器指定版本、库、资源和配置根目录。新目录首次启动会下载游戏文件。也可以从命令行启动独立的隐藏客户端。

```sh
node minecraft-mcp.mjs launch 26.1.2 --agent-jar /absolute/path/minecraft-mcp-0.4.0-agent.jar --port 19876
```

## 一次可回读的操作

1. 已有实例时调用 `get_minecraft_status`，核对 `port`、`pid`、`backend` 和 `instanceId`。需要桥启动时，先在独立桥中调用 `launch_minecraft`，参数为 `{"version":"26.1.2"}`，然后等到该 PID 的 `connected` 为真。
2. 通过 `live_control` 发送 `{"action":"observe","image":true,"maxSize":960}`。结果包含 `tick`、当前界面和控件 ID、玩家位置、准星命中点及游戏内 PNG。图像从后续渲染帧读取；需要严格确认操作时检查返回的运行记录和最新状态。
3. 调用 `enter_control_mode`，确认 `control_mode` 为真。NeoForge 开发环境启动时会自动授权一次。原版代理默认只读。
4. 在 `live_control` 提交动作。界面步骤使用最新的 `screenId` 和 `widgetId`。进入世界且关闭菜单后可以运行下面的示例。

```json
{
  "action": "run",
  "steps": [
    {"action": "look", "yaw": 45, "pitch": 10},
    {"action": "input", "keys": {"forward": true, "jump": true}, "ticks": 8},
    {"action": "release", "delay": 9}
  ]
}
```

`run.runId` 是本次队列的回执。使用 `{"action":"observe","afterTick":42}` 等待比上次更新的游戏刻，最长等待两秒。按 `run.status`、`run.results`、`remaining` 和新的位置或界面判断结果。图像失败会保留动作回执并给出 `imageError`。取消时传 `{"action":"cancel","runId":"<run.runId>"}`，结束时调用 `exit_control_mode`。

同一实例同时执行一条队列，最多 64 步，累计等待最多 200 游戏刻，最迟 15 秒过期。`delay` 相对于前一步。队列在下一客户端刻开始执行，退出控制、实例上下文变化或旧界面 ID 会终止余下动作。已执行的动作保留。新进程复用端口时，先核对 `candidate`，用 `get_minecraft_status` 的 `selectInstanceId` 显式选择，再次进入控制模式。断线和超时后先读状态。

## 工具与范围

| 工具 | 用法 |
| --- | --- |
| `live_control` | 观察、等待下一刻、顺序执行、取消和游戏帧回读 |
| `gui_control` | `list`、点击、拖拽、滚动、悬停事件、控件焦点、Unicode 输入和按键，坐标支持 GUI 单位或帧缓冲像素 |
| `player_control` | 状态、物品栏、视角、限时按键、使用物品、切换栏位和单人世界直接操作 |
| `entity_control` | 按范围或 UUID 查找实体，使用游戏交互或单人世界实体管理 |
| `block_control` | 方块状态、放置、破坏和受限填充，最多 4096 个已加载位置 |
| `screenshot`、`screenshot_to_file` | 读取游戏主渲染目标，返回 PNG、网格和尺寸，或保存文件 |

`simulate` 在游戏内部发送事件。`direct` 的世界写入通过集成服务器执行，多人游戏操作受到服务器规则限制。内置输入路径只在游戏内工作，保留真实输入的鼠标所有权。`release_mouse` 作为兼容查询报告原生光标操作已禁用。`paste_text` 直接写入字符。客户端插件自身的外部行为取决于插件实现。

HTTP 监听 `127.0.0.1`。桥对 `/api/bound/cmd` 和 `/api/bound/screenshot` 发送实例身份。端口和实例标识用于防止串线，本机进程仍处于同一信任边界。代理使用绑定路由。模组额外保留已有本机调试页与直连接口。

## 构建和验证

在本仓库根目录使用 Gradle wrapper。Windows 使用 `gradlew.bat`。构建需要 Java 25、Node.js 20+ 和 npm。

```sh
./gradlew jar agentJar checkBridge probeBridge packageConsumerBridge
```

`probeBridge` 通过 stdio 检查工具注册。运行时探针要求已设置 `MC_MCP_PORT` 并已启动相应客户端。

```sh
node packages/minecraft-mod-mcp/scripts/check-tools.mjs --runtime
```

构建产物及消费方式见[消费方分发](CONSUMER_DISTRIBUTION.md)。上游作者、适配内容和许可见[来源记录](SOURCE_PROVENANCE.md)。
