package com.nanitecraft.nanite.debug;

public final class NaniteDebug {
	private static volatile long lastRenderNanos;
	private static volatile boolean debugVisuals = true;

	private NaniteDebug() {}

	public static void markRender() {
		lastRenderNanos = System.nanoTime();
	}

	public static boolean isActive() {
		long ageNanos = System.nanoTime() - lastRenderNanos;
		return ageNanos >= 0 && ageNanos < 1_000_000_000L;
	}

	public static boolean isDebugVisuals() {
		return debugVisuals;
	}

	public static void toggleDebugVisuals() {
		debugVisuals = !debugVisuals;
	}

	public static void setDebugVisuals(boolean enabled) {
		debugVisuals = enabled;
	}
}
