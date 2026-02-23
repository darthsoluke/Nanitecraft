package com.nanitecraft.mixin.client;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.nanitecraft.nanite.render.NaniteRenderHook;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.util.profiling.ProfilerFiller;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class NaniteLevelRendererMixin {
	@Unique
	private static boolean nanitecraft$renderedOpaque;

	@Inject(
		method = "addMainPass",
		at = @At("HEAD")
	)
	private void nanitecraft$beginMainPass(
		FrameGraphBuilder frameGraphBuilder,
		Frustum frustum,
		Matrix4f viewMatrix,
		GpuBufferSlice gpuBufferSlice,
		boolean bl,
		LevelRenderState levelRenderState,
		DeltaTracker deltaTracker,
		ProfilerFiller profilerFiller,
		CallbackInfo ci
	) {
		nanitecraft$renderedOpaque = false;
		NaniteRenderHook.beginFrame(viewMatrix, frustum, levelRenderState);
	}

	@Inject(
		method = "addMainPass",
		at = @At("RETURN")
	)
	private void nanitecraft$endMainPass(
		FrameGraphBuilder frameGraphBuilder,
		Frustum frustum,
		Matrix4f viewMatrix,
		GpuBufferSlice gpuBufferSlice,
		boolean bl,
		LevelRenderState levelRenderState,
		DeltaTracker deltaTracker,
		ProfilerFiller profilerFiller,
		CallbackInfo ci
	) {
		// Render later via WorldRenderEvents.END to avoid being overwritten by vanilla passes.
	}

}
