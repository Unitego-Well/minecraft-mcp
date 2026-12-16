package xyz.langyo.minecraft.mcp.mod.util.client.control;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import xyz.langyo.minecraft.mcp.common.ControlModeHelper;
import xyz.langyo.minecraft.mcp.common.McpExtensionRegistry;

import java.util.ArrayDeque;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static xyz.langyo.minecraft.mcp.mod.util.client.control.ControlRequestUtil.*;

/** Shared client-tick scheduler. All mutable game state and queue operations run on the client thread. */
public final class GameControl {
    private static final int MAX_STEPS = 64;
    private static final Set<String> PLAYER_ACTIONS = Set.of("input", "release", "look", "select_slot", "attack", "use");
    private static final Set<String> GUI_ACTIONS = Set.of("click", "drag", "scroll", "move", "type", "key", "close", "set_text", "focus");
    private static final Object CLOCK = new Object();
    private static volatile long tick;
    private static final ArrayDeque<Step> pending = new ArrayDeque<>();
    private static final JsonObject lastRun = new JsonObject();
    private static long session;
    private static long expires;
    private static Object owner;
    private static Object level;
    private static boolean advancing;

    private GameControl() {}

    public static void register() {
        McpExtensionRegistry.register("gui_control", false, GuiControlUtil::handle);
        McpExtensionRegistry.register("player_control", false, PlayerControlUtil::handle);
        McpExtensionRegistry.register("entity_control", false, EntityControlUtil::handle);
        McpExtensionRegistry.register("block_control", false, BlockControlUtil::handle);
        McpExtensionRegistry.register("live_control", false, GameControl::handle);
    }

    public static void beforeTick() {
        PlayerControlUtil.checkContext();
        if (advancing || pending.isEmpty()) return;
        advancing = true;
        try {
            ControlModeHelper.runSyntheticInput(GameControl::advance);
        } finally {
            advancing = false;
        }
    }

    public static void afterTick() {
        PlayerControlUtil.tick();
        synchronized (CLOCK) {
            tick++;
            CLOCK.notifyAll();
        }
    }

    private static JsonObject handle(JsonObject request) {
        String action = text(request, "action", "observe");
        if (action.equals("observe") && request.has("afterTick")) {
            long previous = integer(request, "afterTick", 0, Integer.MAX_VALUE);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            synchronized (CLOCK) {
                while (tick <= previous && !Minecraft.getInstance().isSameThread()) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) return failure("TICK_TIMEOUT", "No newer client tick within two seconds.");
                    try {
                        TimeUnit.NANOSECONDS.timedWait(CLOCK, remaining);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return failure("INTERRUPTED", "Observation was interrupted.");
                    }
                }
            }
        }
        if (action.equals("observe")) return client(false, GameControl::snapshot);
        return screenAction(() -> {
            switch (action) {
                case "run" -> schedule(request);
                case "cancel" -> {
                    if (request.has("runId")) {
                        require(text(request, "runId").equals(text(lastRun, "runId", "")), "STALE_RUN", "Run changed.");
                    }
                    stop("cancelled");
                }
                default -> throw new IllegalArgumentException("Unknown live action.");
            }
            return snapshot();
        });
    }

    private static void schedule(JsonObject request) {
        require(!advancing && pending.isEmpty(), "BUSY", "Cancel the running sequence first.");
        require(request.has("steps") && request.get("steps").isJsonArray(), "INVALID_REQUEST", "Provide steps.");
        var steps = request.getAsJsonArray("steps");
        require(!steps.isEmpty() && steps.size() <= MAX_STEPS, "INVALID_REQUEST", "Expected 1..64 steps.");
        var prepared = new ArrayDeque<Step>();
        long due = tick;
        var client = Minecraft.getInstance();
        for (var step : steps) {
            var item = step.getAsJsonObject();
            due += item.has("delay") ? integer(item, "delay", 0, MAX_INPUT_TICKS) : 0;
            require(due - tick <= MAX_INPUT_TICKS, "INVALID_REQUEST", "Sequence exceeds 200 ticks.");
            String action = text(item, "action");
            boolean gui = GUI_ACTIONS.contains(action);
            require(gui || PLAYER_ACTIONS.contains(action), "INVALID_REQUEST", "Unsupported step: " + action);
            if (gui) {
                require(client.screen != null && text(item, "screenId").equals(GuiControlUtil.id(client.screen)),
                        "STALE_SCREEN", "Observe the current screen before scheduling GUI steps.");
            } else {
                require(text(item, "mode", "simulate").equals("simulate"), "INVALID_REQUEST", "Player steps use simulation.");
            }
            prepared.add(new Step(due, gui, item));
        }
        session = ControlModeHelper.session();
        owner = client.player;
        level = client.level;
        expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        lastRun.addProperty("runId", UUID.randomUUID().toString());
        lastRun.addProperty("status", "running");
        lastRun.add("results", new JsonArray());
        // Return the run ID before a slow button (e.g. Create World) enters a nested game loop.
        pending.addAll(prepared);
    }

    private static void advance() {
        var client = Minecraft.getInstance();
        while (!pending.isEmpty()) {
            if (!ControlModeHelper.isMcpControlMode() || session != ControlModeHelper.session()
                    || owner != client.player || level != client.level || System.nanoTime() > expires) {
                stop("expired");
                return;
            }
            if (pending.getFirst().due() > tick) return;
            var step = pending.removeFirst();
            var result = step.gui() ? GuiControlUtil.handle(step.input()) : PlayerControlUtil.handle(step.input());
            result.addProperty("tick", tick);
            lastRun.getAsJsonArray("results").add(result);
            var data = result.getAsJsonObject("data");
            if (!result.get("ok").getAsBoolean() || data != null && data.has("accepted") && !data.get("accepted").getAsBoolean()) {
                stop("failed");
                return;
            }
        }
        owner = null;
        level = null;
        lastRun.addProperty("status", "completed");
    }

    private static void stop(String status) {
        pending.clear();
        owner = null;
        level = null;
        PlayerControlUtil.release();
        lastRun.addProperty("status", status);
    }

    private static JsonObject snapshot() {
        var mc = Minecraft.getInstance();
        var state = new JsonObject();
        state.addProperty("tick", tick);
        state.addProperty("controlMode", ControlModeHelper.isMcpControlMode());
        state.addProperty("paused", mc.isPaused());
        state.addProperty("framebufferWidth", mc.getWindow().getWidth());
        state.addProperty("framebufferHeight", mc.getWindow().getHeight());
        state.add("screen", mc.screen == null ? null : GuiControlUtil.describe(mc.screen));
        state.add("player", mc.player == null ? null : entityState(mc.player));
        if (mc.level != null) {
            state.addProperty("dimension", mc.level.dimension().identifier().toString());
            state.addProperty("gameTime", mc.level.getGameTime());
        }
        if (mc.hitResult != null) {
            state.addProperty("targetType", mc.hitResult.getType().name());
            state.add("target", coordinates(mc.hitResult.getLocation()));
        }
        state.addProperty("remaining", pending.size());
        state.add("run", lastRun.deepCopy());
        return state;
    }

    private record Step(long due, boolean gui, JsonObject input) {}
}
