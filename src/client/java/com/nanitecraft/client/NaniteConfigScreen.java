package com.nanitecraft.client;

import com.nanitecraft.nanite.config.NaniteConfig;
import com.nanitecraft.nanite.debug.NaniteDebug;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public final class NaniteConfigScreen extends Screen {
	private final Screen parent;
	private Button debugButton;
	private Button replaceButton;
	private Button occlusionButton;
	private RenderDistanceSlider renderSlider;

	public NaniteConfigScreen(Screen parent) {
		super(Component.literal("NaniteCraft Settings"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int centerX = this.width / 2;
		int y = 40;
		int w = 220;

		debugButton = Button.builder(labelDebug(), button -> {
				NaniteDebug.toggleDebugVisuals();
				NaniteConfig.setDebugVisuals(NaniteDebug.isDebugVisuals());
				button.setMessage(labelDebug());
				NaniteConfig.save();
			})
			.pos(centerX - w / 2, y)
			.size(w, 20)
			.build();
		this.addRenderableWidget(debugButton);
		y += 24;

		replaceButton = Button.builder(labelReplace(), button -> {
				NaniteConfig.setReplaceVanillaTerrain(!NaniteConfig.isReplaceVanillaTerrain());
				button.setMessage(labelReplace());
				NaniteConfig.save();
			})
			.pos(centerX - w / 2, y)
			.size(w, 20)
			.build();
		this.addRenderableWidget(replaceButton);
		y += 24;

		occlusionButton = Button.builder(labelOcclusion(), button -> {
				NaniteConfig.setOcclusionEnabled(!NaniteConfig.isOcclusionEnabled());
				button.setMessage(labelOcclusion());
				NaniteConfig.save();
			})
			.pos(centerX - w / 2, y)
			.size(w, 20)
			.build();
		this.addRenderableWidget(occlusionButton);
		y += 24;

		renderSlider = new RenderDistanceSlider(centerX - w / 2, y, w, 20);
		this.addRenderableWidget(renderSlider);
		y += 28;

		this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> {
				NaniteConfig.save();
				Minecraft.getInstance().setScreen(parent);
			})
			.pos(centerX - 50, y)
			.size(100, 20)
			.build());
	}

	@Override
	public void onClose() {
		NaniteConfig.save();
		Minecraft.getInstance().setScreen(parent);
	}

	private static Component labelDebug() {
		return Component.literal("Debug View: " + (NaniteDebug.isDebugVisuals() ? "ON" : "OFF"));
	}

	private static Component labelReplace() {
		return Component.literal("Replace Vanilla Terrain: " + (NaniteConfig.isReplaceVanillaTerrain() ? "ON" : "OFF"));
	}

	private static Component labelOcclusion() {
		return Component.literal("Occlusion Culling: " + (NaniteConfig.isOcclusionEnabled() ? "ON" : "OFF"));
	}

	private static final class RenderDistanceSlider extends AbstractSliderButton {
		private static final int MIN = 32;
		private static final int MAX = 1024;

		RenderDistanceSlider(int x, int y, int w, int h) {
			super(x, y, w, h, Component.empty(), toValue(NaniteConfig.getRenderDistanceChunks()));
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			int value = fromValue(this.value);
			this.setMessage(Component.literal("Nanite Distance: " + value + " chunks"));
		}

		@Override
		protected void applyValue() {
			int value = fromValue(this.value);
			NaniteConfig.setRenderDistanceChunks(value);
		}

		private static double toValue(int dist) {
			int clamped = Mth.clamp(dist, MIN, MAX);
			return (clamped - MIN) / (double)(MAX - MIN);
		}

		private static int fromValue(double value) {
			return MIN + (int)Math.round(value * (MAX - MIN));
		}
	}
}
