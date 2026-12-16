package xyz.langyo.minecraft.mcp.common;

public final class ControlModeHelper {

    private static volatile boolean mcpControlMode = false;
    private static volatile long session;

    public static long session() { return session; }
    private static volatile long mcpControlModeEnterTime = 0;
    private static volatile long mcpControlModeExitTime = 0;
    private static volatile java.util.function.Consumer<String[]> eventLogger = null;

    private static volatile int overlayResumeX = -999, overlayResumeY = -999, overlayResumeW, overlayResumeH;
    private static volatile int overlayMenuX = -999, overlayMenuY = -999, overlayMenuW, overlayMenuH;
    private static volatile int overlayTransferX = -999, overlayTransferY = -999, overlayTransferW, overlayTransferH;

    private static volatile boolean waitingForRelease = false;

    private static boolean hadScreenOnEnter = false;
    private static final ThreadLocal<Integer> syntheticInputDepth = ThreadLocal.withInitial(() -> 0);

    private ControlModeHelper() {}

    public static void setEventLogger(java.util.function.Consumer<String[]> logger) { eventLogger = logger; }

    private static void logModEvent(String method, String detail) {
        java.util.function.Consumer<String[]> l = eventLogger;
        if (l != null) try { l.accept(new String[]{method, detail}); } catch (Exception ignored) {}
    }

    public static boolean isMcpControlMode() { return mcpControlMode; }

    public static boolean isWaitingForRelease() { return waitingForRelease; }

    public static void clearWaitingForRelease() { waitingForRelease = false; }

    public static boolean shouldSuppressInput() {
        if (!mcpControlMode && mcpControlModeExitTime > 0) {
            return System.currentTimeMillis() - mcpControlModeExitTime < 200;
        }
        return false;
    }

    public static String enterMcpControlMode(Object mc) {
        ReflectionCache.initClassCache();
        try {
            mcpControlMode = true;
            mcpControlModeEnterTime = System.currentTimeMillis();
            try {
                Object s = ReflectionCache.getCurrentScreen(mc);
                hadScreenOnEnter = (s != null);
            } catch (Exception ignored) {}
            logModEvent("enter_control_mode", "MCP actions enabled; native mouse ownership unchanged");
            ReflectionHelper.dbg("enterMcpControlMode: internal actions enabled without native cursor changes");
            return JsonHelper.builder().put("control_mode", true).put("platform", "internal").put("hook", false).build();
        } catch (Exception e) { return JsonHelper.error(e.getMessage()); }
    }

	public static String exitMcpControlMode(Object mc) {
		ReflectionCache.initClassCache();
		try {
			mcpControlMode = false;
			session++;
			mcpControlModeExitTime = System.currentTimeMillis();
			waitingForRelease = false;

			logModEvent("exit_control_mode", "Manual control restored");
			return JsonHelper.kv("control_mode", false);
		} catch (Exception e) {
			return JsonHelper.error(e.getMessage());
		}
	}

    public static void setOverlayButtonBounds(int rx, int ry, int rw, int rh, int mx, int my, int mw, int mh) {
        overlayResumeX = rx; overlayResumeY = ry; overlayResumeW = rw; overlayResumeH = rh;
        overlayMenuX = mx; overlayMenuY = my; overlayMenuW = mw; overlayMenuH = mh;
    }

    public static void setTransferButtonBounds(int x, int y, int w, int h) {
        overlayTransferX = x; overlayTransferY = y; overlayTransferW = w; overlayTransferH = h;
    }

    public static String handleTransferOverlayClick(int guiX, int guiY, Object mc) {
        if (mcpControlMode) return "already_in_control_mode";
        if (System.currentTimeMillis() - mcpControlModeExitTime < 500) return "cooldown";
        boolean hit = guiX >= overlayTransferX && guiX <= overlayTransferX + overlayTransferW
                   && guiY >= overlayTransferY && guiY <= overlayTransferY + overlayTransferH;
        if (hit) {
            enterMcpControlMode(mc);
            try {
                Object screen = ReflectionCache.getCurrentScreen(mc);
                if (screen != null) {
                    String cn = screen.getClass().getName().toLowerCase();
                    if (cn.contains("ingamemenu") || cn.contains("pausemenu") || cn.contains("pausescreen")
                            || cn.contains("gamemenu") || cn.contains("options")) {
                        for (java.lang.reflect.Method m : mc.getClass().getMethods()) {
                            String n = m.getName();
                            if ((n.equals("displayGuiScreen") || n.equals("setScreen") || n.equals("func_147108_a"))
                                    && m.getParameterCount() == 1) {
                                m.invoke(mc, (Object) null);
                                break;
                            }
                        }
                    }
                }
            } catch (Exception e) {
                System.err.println("[MCP] handleTransferOverlayClick closeScreen failed: " + e.getMessage());
            }
            return "transfer_to_mcp";
        }
        return "missed";
    }

    public static String handleOverlayClick(int guiX, int guiY, Object mc) {
        if (!mcpControlMode) return "not_in_control_mode";
        if (System.currentTimeMillis() - mcpControlModeEnterTime < 300) return "cooldown";
        boolean hitResume = guiX >= overlayResumeX && guiX <= overlayResumeX + overlayResumeW
                         && guiY >= overlayResumeY && guiY <= overlayResumeY + overlayResumeH;
        boolean hitMenu = guiX >= overlayMenuX && guiX <= overlayMenuX + overlayMenuW
                       && guiY >= overlayMenuY && guiY <= overlayMenuY + overlayMenuH;
        if (hitResume) {
            exitMcpControlMode(mc);
            return "resume_manual";
        }
        if (hitMenu) {
            exitMcpControlMode(mc);
            ReflectionHelper.openPauseMenu(mc);
            return "system_menu";
        }
        return "blocked";
    }

    public static boolean isMouseReleaseActive() { return false; }

    public static boolean isSyntheticInput() {
        return syntheticInputDepth.get() > 0;
    }

    public static void runSyntheticInput(Runnable operation) {
        int previous = syntheticInputDepth.get();
        syntheticInputDepth.set(previous + 1);
        try {
            operation.run();
        } finally {
            if (previous == 0) {
                syntheticInputDepth.remove();
            } else {
                syntheticInputDepth.set(previous);
            }
        }
    }

    public static String releaseMouse(Object mc) {
        // Old clients can still probe this command, but never change the window's native capture.
        return JsonHelper.builder().put("mouse_released", false).put("platform", "internal")
                .put("reason", "Native cursor changes are disabled").build();
    }

    public static String getMcpControlPauseTransferTranslationKey() { return "mcpmod.control.transfer"; }
}
