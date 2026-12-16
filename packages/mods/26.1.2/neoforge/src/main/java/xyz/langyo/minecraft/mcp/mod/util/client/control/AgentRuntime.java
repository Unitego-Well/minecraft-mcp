package xyz.langyo.minecraft.mcp.mod.util.client.control;

import net.minecraft.client.Minecraft;
import xyz.langyo.minecraft.mcp.common.ControlModeHelper;
import xyz.langyo.minecraft.mcp.common.McpConfig;
import xyz.langyo.minecraft.mcp.common.McpHttpServer;
import xyz.langyo.minecraft.mcp.common.ReflectedInputHandler;
import xyz.langyo.minecraft.mcp.common.ReflectionHelper;
import xyz.langyo.minecraft.mcp.common.ScreenshotHelper;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Loaded by the startup agent with Minecraft as the parent, independent of NeoForge. */
public final class AgentRuntime implements IntConsumer, BooleanSupplier {
    private final McpHttpServer server;

    public AgentRuntime() throws IOException {
        var minecraft = Minecraft.getInstance();
        ReflectionHelper.setMinecraftInstance(minecraft);
        GameControl.register();
        var handler = new ReflectedInputHandler(ReflectedInputHandler::executeOnRenderThread);
        server = new McpHttpServer(handler, McpConfig.getServerPort(), true);
        server.start();
        System.err.println("[Minecraft MCP] Agent ready on 127.0.0.1:" + server.getPort());
    }

    @Override public boolean getAsBoolean() { return ControlModeHelper.isSyntheticInput(); }

    @Override public void accept(int phase) {
        switch (phase) {
            case 0 -> GameControl.beforeTick();
            case 1 -> GameControl.afterTick();
            case 2 -> ScreenshotHelper.onRenderFrame(Minecraft.getInstance());
            case 3 -> server.stop();
            default -> throw new IllegalArgumentException("Unknown client phase");
        }
    }
}
