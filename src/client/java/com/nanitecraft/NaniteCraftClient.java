package com.nanitecraft;

import com.nanitecraft.nanite.NaniteInit;
import com.nanitecraft.nanite.config.NaniteConfig;
import com.nanitecraft.nanite.debug.NaniteDebug;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.nanitecraft.nanite.render.NaniteRenderHook;
import com.nanitecraft.client.NaniteConfigScreen;
import org.lwjgl.glfw.GLFW;

public class NaniteCraftClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("NaniteCraft");
	private static volatile long lastHudLogNanos;
	private static volatile boolean sentHudMessage;
	private static KeyMapping toggleDebugKey;
	private static KeyMapping openConfigKey;
	private static KeyMapping toggleVanillaKey;
	private static long lastConfigCheckNanos;

	@Override
	public void onInitializeClient() {
		LOGGER.info("NaniteCraft client init");
		NaniteConfig.load();
		NaniteInit.initClient();
		NaniteDebug.setDebugVisuals(NaniteConfig.isDebugVisuals());
		HudRenderCallback.EVENT.register(this::onHudRender);
		toggleDebugKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.nanitecraft.toggle_debug",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_F6,
			KeyMapping.Category.MISC
		));
		openConfigKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.nanitecraft.open_config",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_F7,
			KeyMapping.Category.MISC
		));
		toggleVanillaKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.nanitecraft.toggle_vanilla",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_F8,
			KeyMapping.Category.MISC
		));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (toggleDebugKey.consumeClick()) {
				NaniteDebug.toggleDebugVisuals();
				NaniteConfig.setDebugVisuals(NaniteDebug.isDebugVisuals());
				NaniteConfig.save();
				if (client.player != null) {
					client.gui.getChat().addMessage(Component.literal(
						NaniteDebug.isDebugVisuals() ? "NaniteCraft: Debug view ON" : "NaniteCraft: Debug view OFF"
					));
				}
			}
			while (openConfigKey.consumeClick()) {
				client.setScreen(new NaniteConfigScreen(client.screen));
			}
			while (toggleVanillaKey.consumeClick()) {
				boolean newVal = !NaniteConfig.isReplaceVanillaTerrain();
				NaniteConfig.setReplaceVanillaTerrain(newVal);
				NaniteConfig.save();
				if (client.player != null) {
					client.gui.getChat().addMessage(Component.literal(
						newVal ? "NaniteCraft: Replacing vanilla terrain (ON)" : "NaniteCraft: Vanilla terrain (OFF)"
					));
				}
			}
			long now = System.nanoTime();
			if (now - lastConfigCheckNanos > 1_000_000_000L) {
				lastConfigCheckNanos = now;
				NaniteConfig.reloadIfChanged();
				NaniteDebug.setDebugVisuals(NaniteConfig.isDebugVisuals());
			}
		});
		WorldRenderEvents.END_MAIN.register(context -> {
			NaniteRenderHook.renderOpaque(Minecraft.getInstance().getMainRenderTarget());
			NaniteRenderHook.endFrame();
		});
	}

	private void onHudRender(GuiGraphics graphics, net.minecraft.client.DeltaTracker deltaTracker) {
		long now = System.nanoTime();
		if (now - lastHudLogNanos > 1_000_000_000L) {
			lastHudLogNanos = now;
			LOGGER.info("NaniteCraft HUD callback active");
		}
		boolean active = NaniteDebug.isActive();
		String mode = NaniteDebug.isDebugVisuals() ? "Debug" : "Real";
		String text = active ? "NaniteCraft: ACTIVE (" + mode + ")" : "NaniteCraft: inactive";
		int color = active ? 0xFF00FF00 : 0xFFFF5555;
		int w = graphics.guiWidth();
		int h = graphics.guiHeight();
		int boxW = Math.min(320, w);
		int boxH = Math.min(28, h);
		graphics.fill(4, 4, 4 + boxW, 4 + boxH, 0xAA000000);
		graphics.drawString(Minecraft.getInstance().font, text, 10, 10, color, false);
		if (!sentHudMessage && Minecraft.getInstance().player != null) {
			sentHudMessage = true;
			Minecraft.getInstance().gui.getChat().addMessage(Component.literal("NaniteCraft HUD callback active (diagnostic)"));
		}
	}
}


