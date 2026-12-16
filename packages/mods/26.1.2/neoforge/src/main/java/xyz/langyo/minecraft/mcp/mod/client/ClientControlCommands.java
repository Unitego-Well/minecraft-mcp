package xyz.langyo.minecraft.mcp.mod.client;

import xyz.langyo.minecraft.mcp.mod.events.client.McpInputEvents;
import xyz.langyo.minecraft.mcp.mod.util.client.control.GameControl;

public class ClientControlCommands {
    public static void register() {
        GameControl.register();
        McpInputEvents.register();
    }
}
