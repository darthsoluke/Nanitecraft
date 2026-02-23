package com.nanitecraft.nanite.render;

import com.nanitecraft.nanite.iris.IrisBridge;

public final class NaniteRenderer {
	private static boolean initialized;

	private NaniteRenderer() {}

	public static void initialize() {
		if (initialized) return;
		if (com.mojang.blaze3d.systems.RenderSystem.tryGetDevice() == null) return;
		initialized = true;
		NanitePipelines.initialize();
		NaniteGpuResources.initialize();
		IrisBridge.assignTerrainPipeline(NanitePipelines.NANITE_TERRAIN);
	}

	public static boolean isInitialized() {
		return initialized;
	}
}
