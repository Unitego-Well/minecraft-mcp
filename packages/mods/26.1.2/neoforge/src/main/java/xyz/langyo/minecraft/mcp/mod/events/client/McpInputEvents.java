package xyz.langyo.minecraft.mcp.mod.events.client;

import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import xyz.langyo.minecraft.mcp.mod.util.client.control.GameControl;

public class McpInputEvents {
	public static void register() {
		NeoForge.EVENT_BUS.addListener(McpInputEvents::beforeClientTick);
		NeoForge.EVENT_BUS.addListener(McpInputEvents::onClientTick);
	}

	private static void beforeClientTick(ClientTickEvent.Pre event) {
		GameControl.beforeTick();
	}

	private static void onClientTick(ClientTickEvent.Post event) {
		GameControl.afterTick();
	}
}
