package com.nanitecraft.nanite.iris;

import com.mojang.blaze3d.pipeline.RenderPipeline;

public final class IrisBridge {
	private static final boolean AVAILABLE;
	private static Object api;

	static {
		boolean available;
		try {
			Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			available = true;
		} catch (ClassNotFoundException ex) {
			available = false;
		}
		AVAILABLE = available;
	}

	private IrisBridge() {}

	public static void initialize() {
		if (!AVAILABLE) return;
		api = net.irisshaders.iris.api.v0.IrisApi.getInstance();
	}

	public static boolean isAvailable() {
		return AVAILABLE && api != null;
	}

	public static void assignTerrainPipeline(RenderPipeline pipeline) {
		if (!isAvailable()) return;
		net.irisshaders.iris.api.v0.IrisApi iris = (net.irisshaders.iris.api.v0.IrisApi) api;
		// Only register when a shaderpack is actually active to avoid unnecessary overrides.
		if (!iris.isShaderPackInUse()) return;
		iris.assignPipeline(pipeline, net.irisshaders.iris.api.v0.IrisProgram.TERRAIN_SOLID);
	}
}
