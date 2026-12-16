import assert from "node:assert/strict";
import {fileURLToPath} from "node:url";
import {Client} from "@modelcontextprotocol/sdk/client/index.js";
import {StdioClientTransport} from "@modelcontextprotocol/sdk/client/stdio.js";

const runtime = process.argv.includes("--runtime");
if (runtime && !process.env.MC_MCP_PORT) throw new Error("Use MC_MCP_PORT to select the test client.");
const client = new Client({name: "minecraft-mcp-probe", version: "1.0.0"});
const transport = new StdioClientTransport({
    command: process.execPath,
    args: [fileURLToPath(new URL("../dist/cli.js", import.meta.url)), "mcp", "--no-discover"],
    env: runtime ? {MC_MCP_PORT: process.env.MC_MCP_PORT} : {},
    stderr: "pipe",
});
try {
    await client.connect(transport);
    const {tools} = await client.listTools();
    const names = new Set(tools.map(tool => tool.name));
    assert.equal(names.size, tools.length);
    for (const name of ["ping", "screenshot", "get_minecraft_status", "gui_control", "player_control",
        "block_control", "entity_control", "live_control", "enter_control_mode", "exit_control_mode"]) {
        assert.ok(names.has(name), "Missing " + name);
    }
    assert.ok(!tools.some(tool => tool.name.startsWith("effect_") || tool.name.startsWith("photon_")));
    const summary = {ok: true, toolCount: tools.length};
    if (runtime) {
        const status = await client.callTool({name: "get_minecraft_status", arguments: {}});
        const instance = JSON.parse(status.content[0].text);
        assert.equal(instance.connected, true);
        assert.equal(instance.port, Number(process.env.MC_MCP_PORT));
        const first = await client.callTool({name: "live_control", arguments: {action: "observe"}});
        assert.equal(first.structuredContent?.ok, true, JSON.stringify(first.content));
        const tick = first.structuredContent.data.tick;
        const next = await client.callTool({name: "live_control", arguments: {afterTick: tick, image: true, maxSize: 320}});
        assert.ok(next.structuredContent?.data?.tick > tick);
        const image = next.content.find(part => part.type === "image");
        assert.equal(image?.mimeType, "image/png", next.structuredContent?.data?.imageError);
        assert.equal(Buffer.from(image.data, "base64").subarray(0, 8).toString("hex"), "89504e470d0a1a0a");
        Object.assign(summary, {backend: instance.backend, pid: instance.pid, tick, nextTick: next.structuredContent.data.tick});
    }
    console.log(JSON.stringify(summary));
} finally {
    await client.close();
}
