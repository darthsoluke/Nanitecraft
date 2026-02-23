package com.nanitecraft.nanite.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

public final class NanitePipelines {
	public static RenderPipeline NANITE_TERRAIN;
	public static RenderPipeline NANITE_RESOLVE;
	public static RenderPipeline NANITE_RESOLVE_REAL;
	private static boolean initialized;

	private NanitePipelines() {}

	public static void initialize() {
		if (initialized) return;
		initialized = true;

		NANITE_TERRAIN = RenderPipelines.register(RenderPipeline.builder()
			.withLocation(Identifier.fromNamespaceAndPath("nanitecraft", "pipeline/nanite_terrain"))
			.withVertexShader(Identifier.fromNamespaceAndPath("nanitecraft", "core/nanite_terrain"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("nanitecraft", "core/nanite_terrain"))
			.withUniform("NaniteView", UniformType.UNIFORM_BUFFER)
			.withUniform("NaniteClusters", UniformType.UNIFORM_BUFFER)
			.withUniform("NaniteTiles", UniformType.UNIFORM_BUFFER)
			.withSampler("BlockDataSampler")
			.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
			.withDepthWrite(true)
			.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
			.build());

		NANITE_RESOLVE = RenderPipelines.register(RenderPipeline.builder()
			.withLocation(Identifier.fromNamespaceAndPath("nanitecraft", "pipeline/nanite_resolve"))
			.withVertexShader(Identifier.fromNamespaceAndPath("nanitecraft", "core/nanite_resolve"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("nanitecraft", "core/nanite_resolve"))
			.withSampler("Sampler0")
			.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
			.withDepthWrite(false)
			.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
			.build());

		NANITE_RESOLVE_REAL = RenderPipelines.register(RenderPipeline.builder()
			.withLocation(Identifier.fromNamespaceAndPath("nanitecraft", "pipeline/nanite_resolve_real"))
			.withVertexShader(Identifier.fromNamespaceAndPath("nanitecraft", "core/nanite_resolve"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("nanitecraft", "core/nanite_resolve_real"))
			.withSampler("Sampler0")
			.withSampler("AtlasSampler")
			.withSampler("DepthSampler")
			.withUniform("NaniteMaterials", UniformType.UNIFORM_BUFFER)
			.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
			.withDepthWrite(true)
			.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
			.build());
	}
}
