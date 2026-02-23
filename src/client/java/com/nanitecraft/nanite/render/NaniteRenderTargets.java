package com.nanitecraft.nanite.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;

public final class NaniteRenderTargets {
	private TextureTarget visTarget;

	public RenderTarget getOrCreateVisTarget(int width, int height) {
		if (visTarget == null) {
			visTarget = new TextureTarget("Nanite Vis", width, height, true);
			return visTarget;
		}
		if (visTarget.width != width || visTarget.height != height) {
			visTarget.resize(width, height);
		}
		return visTarget;
	}
}
