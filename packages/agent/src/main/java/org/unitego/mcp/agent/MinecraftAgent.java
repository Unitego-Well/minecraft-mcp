package org.unitego.mcp.agent;

import java.lang.instrument.Instrumentation;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Startup only. The agent has no dependency on Minecraft, a mod loader or an attach service. */
public final class MinecraftAgent {
    private static final String RUNTIME = "xyz.langyo.minecraft.mcp.mod.util.client.control.AgentRuntime";
    private static volatile IntConsumer runtime;
    private static volatile BooleanSupplier synthetic;
    private static boolean initialized;

    private MinecraftAgent() {}

    public static void premain(String options, Instrumentation instrumentation) {
        boolean hidden = Boolean.parseBoolean(System.getProperty("mcp.hidden", "true"));
        instrumentation.addTransformer(new GameTransformer(hidden));
    }

    public static boolean isSynthetic() {
        var guard = synthetic;
        return guard != null && guard.getAsBoolean();
    }

    // Only called from Minecraft's own client thread. Keep the hook ABI JDK-only.
    public static void onEvent(Object minecraft, int phase) {
        if (!initialized) {
            initialized = true;
            try {
                var source = MinecraftAgent.class.getProtectionDomain().getCodeSource().getLocation();
                var classes = URI.create("jar:" + source.toExternalForm() + "!/runtime/").toURL();
                var loader = new URLClassLoader("mcp-runtime", new URL[]{classes}, minecraft.getClass().getClassLoader());
                var loaded = loader.loadClass(RUNTIME).getConstructor().newInstance();
                synthetic = (BooleanSupplier) loaded;
                runtime = (IntConsumer) loaded;
            } catch (ReflectiveOperationException | java.io.IOException | LinkageError exception) {
                System.err.println("[Minecraft MCP] Runtime startup failed: " + exception);
                exception.printStackTrace(System.err);
            }
        }
        var callback = runtime;
        if (callback != null) {
            try {
                callback.accept(phase);
            } catch (RuntimeException | LinkageError failure) {
                runtime = null;
                System.err.println("[Minecraft MCP] Disabling failed client callback: " + failure);
                failure.printStackTrace(System.err);
                callback.accept(3);
            }
        }
    }
}
