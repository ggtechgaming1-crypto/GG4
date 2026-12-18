package com.ggtech.pgps4;

public final class RenderFrameMonitor {
    private RenderFrameMonitor() {}

    public static boolean preload() {
        try {
            System.loadLibrary("gg4_render_pacing");
            return true;
        } catch (LinkageError | SecurityException unavailable) {
            return false;
        }
    }

    public static native boolean nativeStart(int target);
    public static native String nativeStats();
}
