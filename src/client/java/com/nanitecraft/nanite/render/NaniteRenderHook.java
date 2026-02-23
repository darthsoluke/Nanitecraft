package com.nanitecraft.nanite.render;

import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import com.nanitecraft.nanite.config.NaniteConfig;
import com.nanitecraft.nanite.debug.NaniteDebug;

import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import com.mojang.blaze3d.pipeline.RenderTarget;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.OptionalDouble;
import java.util.OptionalInt;

public final class NaniteRenderHook {
	private static final Logger LOGGER = LoggerFactory.getLogger("NaniteCraft");
	private static final ThreadLocal<FrameState> FRAME_STATE = new ThreadLocal<>();
	private static final NaniteRenderTargets TARGETS = new NaniteRenderTargets();
	private static long lastDiagLog;

	private NaniteRenderHook() {}

	public static void beginFrame(Matrix4f viewMatrix, net.minecraft.client.renderer.culling.Frustum frustum, LevelRenderState levelRenderState) {
		FRAME_STATE.set(new FrameState(viewMatrix, frustum, levelRenderState));
	}

	public static void endFrame() {
		FRAME_STATE.remove();
	}

	public static void renderOpaque(RenderTarget renderTarget) {
		NaniteRenderer.initialize();
		if (!NaniteRenderer.isInitialized()) return;
		if (!NaniteConfig.isReplaceVanillaTerrain()) return;
		NaniteDebug.markRender();
		if (FRAME_STATE.get() == null) return;

		int width = renderTarget.width;
		int height = renderTarget.height;
		RenderTarget visTarget = TARGETS.getOrCreateVisTarget(width, height);

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();

		// Step 1: Camera data for ray construction
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		float camX = (float) camera.position().x;
		float camY = (float) camera.position().y;
		float camZ = (float) camera.position().z;
		// Build projection and inverse view-projection matrices
		float fov;
		try {
			var m = Minecraft.getInstance().gameRenderer.getClass().getDeclaredMethod("getFov", Camera.class, float.class, boolean.class);
			m.setAccessible(true);
			fov = ((Number) m.invoke(Minecraft.getInstance().gameRenderer, camera, 1.0f, true)).floatValue();
		} catch (Exception e) {
			fov = Minecraft.getInstance().options.fov().get().floatValue();
		}
		Matrix4f vm = FRAME_STATE.get().viewMatrix();
		Matrix4f proj = Minecraft.getInstance().gameRenderer.getProjectionMatrix(fov);
		Matrix4f viewProj = new Matrix4f(proj).mul(vm);
		Matrix4f invViewProj = new Matrix4f(viewProj).invert();
		float renderDist = Math.min(Minecraft.getInstance().options.renderDistance().get(), 8) * 16.0f;

		NaniteGpuResources.updateView(camX, camY, camZ, renderDist, invViewProj, viewProj);

		// Upload all visible clusters, assign tiles, fill materials
		var level = Minecraft.getInstance().level;
		if (level != null) {
			NaniteGpuResources.updateClustersFromWorld(level, camX, camY, camZ, renderDist, 0.0f);
			NaniteGpuResources.updateVisibleWithFrustum(FRAME_STATE.get().frustum(), viewProj, camX, camY, camZ, renderDist);
			NaniteGpuResources.updateMaterialsFromWorld(level);
		}

		// Pass 1: Terrain → vis buffer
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
			if (!NaniteDebug.isDebugVisuals() && visTarget.getDepthTextureView() != null) {
				pass.bindTexture("DepthSampler",
					visTarget.getDepthTextureView(),
					RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			}
			pass.draw(0, 3);
		}
	}

	private record FrameState(Matrix4f viewMatrix, net.minecraft.client.renderer.culling.Frustum frustum, LevelRenderState levelRenderState) {}
}
