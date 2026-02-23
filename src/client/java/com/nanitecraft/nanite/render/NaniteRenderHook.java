package com.nanitecraft.nanite.render;

import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import com.nanitecraft.nanite.config.NaniteConfig;
import com.nanitecraft.nanite.debug.NaniteDebug;
import net.minecraft.client.renderer.state.LevelRenderState;
import com.mojang.blaze3d.pipeline.RenderTarget;
import org.joml.Matrix4f;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.client.renderer.texture.TextureAtlas;

public final class NaniteRenderHook {
	private static final ThreadLocal<FrameState> FRAME_STATE = new ThreadLocal<>();
	private static final NaniteRenderTargets TARGETS = new NaniteRenderTargets();

	private NaniteRenderHook() {}

	public static void beginFrame(Matrix4f viewMatrix, LevelRenderState levelRenderState) {
		FRAME_STATE.set(new FrameState(viewMatrix, levelRenderState));
	}

	public static void endFrame() {
		FRAME_STATE.remove();
	}

	public static void renderOpaque(RenderTarget renderTarget) {
		NaniteRenderer.initialize();
		if (!NaniteRenderer.isInitialized()) return;
		NaniteDebug.markRender();
		if (FRAME_STATE.get() == null) return;

		int width = renderTarget.width;
		int height = renderTarget.height;
		RenderTarget visTarget = TARGETS.getOrCreateVisTarget(width, height);

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		if (NaniteConfig.isReplaceVanillaTerrain() && renderTarget.getColorTexture() != null) {
			if (renderTarget.getDepthTexture() != null) {
				encoder.clearColorAndDepthTextures(renderTarget.getColorTexture(), 0x00000000, renderTarget.getDepthTexture(), 1.0);
			} else {
				encoder.clearColorTexture(renderTarget.getColorTexture(), 0x00000000);
			}
		}

		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		float camX = (float) camera.position().x;
		float camY = (float) camera.position().y;
		float camZ = (float) camera.position().z;
		float fov = Minecraft.getInstance().options.fov().get().floatValue();
		Matrix4f proj = Minecraft.getInstance().gameRenderer.getProjectionMatrix(fov);
		Matrix4f view = FRAME_STATE.get().viewMatrix() != null
			? new Matrix4f(FRAME_STATE.get().viewMatrix())
			: new Matrix4f().identity().rotate(camera.rotation()).translate(-camX, -camY, -camZ);
		Matrix4f viewProj = new Matrix4f(proj).mul(view);
		Matrix4f invViewProj = new Matrix4f(viewProj).invert();
		Frustum frustum = new Frustum(view, proj);
		frustum.prepare(camX, camY, camZ);

		float renderDist = NaniteConfig.getRenderDistanceChunks() * 16.0f;
		float screenScale = proj.m11() * height * 0.5f;
		ClientLevel level = Minecraft.getInstance().level;

		// Update GPU data
		boolean usedWorld = NaniteGpuResources.updateClustersFromWorld(level, camX, camY, camZ, renderDist, screenScale);
		if (level != null) NaniteGpuResources.updateMaterialsFromWorld(level);
		NaniteGpuResources.updateVisibleWithFrustum(frustum, viewProj, camX, camY, camZ, renderDist);
		NaniteGpuResources.updateView(camX, camY, camZ, renderDist, invViewProj);

		// Pass 1: Terrain (DDA raycasting → vis buffer)
		try (RenderPass pass = encoder.createRenderPass(
				() -> "Nanite Terrain",
				visTarget.getColorTextureView(), OptionalInt.of(0x00000000),
				visTarget.getDepthTextureView(), OptionalDouble.of(1.0))) {
			pass.setPipeline(NanitePipelines.NANITE_TERRAIN);
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("NaniteView", NaniteGpuResources.getViewBuffer());
			pass.setUniform("NaniteClusters", NaniteGpuResources.getClusterBuffer());
			pass.setUniform("NaniteTiles", NaniteGpuResources.getTileBuffer());
			if (NaniteGpuResources.getBlockDataView() != null) {
				pass.bindTexture("BlockDataSampler",
					NaniteGpuResources.getBlockDataView(),
					RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			}
			pass.draw(0, 3);
		}

		// Pass 2: Resolve (vis buffer → final color)
		try (RenderPass pass = encoder.createRenderPass(
				() -> "Nanite Resolve",
				renderTarget.getColorTextureView(), OptionalInt.empty(),
				renderTarget.getDepthTextureView(), OptionalDouble.empty())) {
			pass.setPipeline(NaniteDebug.isDebugVisuals()
				? NanitePipelines.NANITE_RESOLVE : NanitePipelines.NANITE_RESOLVE_REAL);
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("NaniteMaterials", NaniteGpuResources.getMaterialBuffer());
			if (!NaniteDebug.isDebugVisuals()) {
				TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager()
					.getTexture(TextureAtlas.LOCATION_BLOCKS);
				pass.bindTexture("AtlasSampler", atlas.getTextureView(), atlas.getSampler());
			}
			pass.bindTexture("Sampler0",
				visTarget.getColorTextureView(),
				RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			pass.draw(0, 3);
		}

		if (renderTarget.getDepthTextureView() != null && visTarget.getDepthTextureView() != null) {
			renderTarget.copyDepthFrom(visTarget);
		}
	}

	private record FrameState(Matrix4f viewMatrix, LevelRenderState levelRenderState) {}
}
