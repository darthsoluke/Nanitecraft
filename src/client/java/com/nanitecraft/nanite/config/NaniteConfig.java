package com.nanitecraft.nanite.config;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class NaniteConfig {
	private static final String FILE_NAME = "nanitecraft.properties";
	private static final Properties PROPS = new Properties();
	private static Path configPath;
	private static long lastModifiedTime;

	private static boolean renderDistanceOverride = true;
	private static int renderDistanceChunks = 1024;
	private static float lodMaxError = 1.0f;
	private static float lodMinError = 0.1f;
	private static float lodMaxDistance = 1000.0f;
	private static float lodErrorScale = 1.0f;
	private static int maxVisibleClusters = 512;
	private static boolean occlusionEnabled = true;
	private static boolean replaceVanillaTerrain = true;
	private static boolean debugVisuals = true;

	private NaniteConfig() {}

	public static void load() {
		Path configDir = FabricLoader.getInstance().getConfigDir();
		configPath = configDir.resolve(FILE_NAME);
		if (Files.exists(configPath)) {
			try (InputStream in = Files.newInputStream(configPath)) {
				PROPS.load(in);
			} catch (IOException ignored) {
			}
		}
		renderDistanceOverride = getBool("renderDistanceOverride", renderDistanceOverride);
		renderDistanceChunks = getInt("renderDistanceChunks", renderDistanceChunks);
		lodMaxError = getFloat("lodMaxError", lodMaxError);
		lodMinError = getFloat("lodMinError", lodMinError);
		lodMaxDistance = getFloat("lodMaxDistance", lodMaxDistance);
		lodErrorScale = getFloat("lodErrorScale", lodErrorScale);
		maxVisibleClusters = getInt("maxVisibleClusters", maxVisibleClusters);
		occlusionEnabled = getBool("occlusionEnabled", occlusionEnabled);
		replaceVanillaTerrain = getBool("replaceVanillaTerrain", replaceVanillaTerrain);
		debugVisuals = getBool("debugVisuals", debugVisuals);

		save();
		lastModifiedTime = getFileTimestamp();
	}

	public static void save() {
		if (configPath == null) {
			Path configDir = FabricLoader.getInstance().getConfigDir();
			configPath = configDir.resolve(FILE_NAME);
		}
		PROPS.setProperty("renderDistanceOverride", Boolean.toString(renderDistanceOverride));
		PROPS.setProperty("renderDistanceChunks", Integer.toString(renderDistanceChunks));
		PROPS.setProperty("lodMaxError", Float.toString(lodMaxError));
		PROPS.setProperty("lodMinError", Float.toString(lodMinError));
		PROPS.setProperty("lodMaxDistance", Float.toString(lodMaxDistance));
		PROPS.setProperty("lodErrorScale", Float.toString(lodErrorScale));
		PROPS.setProperty("maxVisibleClusters", Integer.toString(maxVisibleClusters));
		PROPS.setProperty("occlusionEnabled", Boolean.toString(occlusionEnabled));
		PROPS.setProperty("replaceVanillaTerrain", Boolean.toString(replaceVanillaTerrain));
		PROPS.setProperty("debugVisuals", Boolean.toString(debugVisuals));
		try {
			Files.createDirectories(configPath.getParent());
			try (OutputStream out = Files.newOutputStream(configPath)) {
				PROPS.store(out, "NaniteCraft config");
			}
		} catch (IOException ignored) {
		}
		lastModifiedTime = getFileTimestamp();
	}

	public static void reloadIfChanged() {
		long ts = getFileTimestamp();
		if (ts != 0L && ts != lastModifiedTime) {
			load();
		}
	}

	private static long getFileTimestamp() {
		try {
			return configPath != null && Files.exists(configPath) ? Files.getLastModifiedTime(configPath).toMillis() : 0L;
		} catch (IOException ignored) {
			return 0L;
		}
	}

	private static boolean getBool(String key, boolean def) {
		String v = PROPS.getProperty(key);
		return v == null ? def : Boolean.parseBoolean(v);
	}

	private static int getInt(String key, int def) {
		String v = PROPS.getProperty(key);
		try {
			return v == null ? def : Integer.parseInt(v);
		} catch (NumberFormatException ex) {
			return def;
		}
	}

	private static float getFloat(String key, float def) {
		String v = PROPS.getProperty(key);
		try {
			return v == null ? def : Float.parseFloat(v);
		} catch (NumberFormatException ex) {
			return def;
		}
	}

	public static boolean isRenderDistanceOverride() {
		return renderDistanceOverride;
	}

	public static int getRenderDistanceChunks() {
		return renderDistanceChunks;
	}

	public static float getLodMaxError() {
		return lodMaxError;
	}

	public static float getLodMinError() {
		return lodMinError;
	}

	public static float getLodMaxDistance() {
		return lodMaxDistance;
	}

	public static float getLodErrorScale() {
		return lodErrorScale;
	}

	public static int getMaxVisibleClusters() {
		return maxVisibleClusters;
	}

	public static boolean isOcclusionEnabled() {
		return occlusionEnabled;
	}

	public static boolean isReplaceVanillaTerrain() {
		return replaceVanillaTerrain;
	}

	public static boolean isDebugVisuals() {
		return debugVisuals;
	}

	public static void setRenderDistanceChunks(int value) {
		renderDistanceChunks = Math.max(2, value);
	}

	public static void setOcclusionEnabled(boolean value) {
		occlusionEnabled = value;
	}

	public static void setReplaceVanillaTerrain(boolean value) {
		replaceVanillaTerrain = value;
	}

	public static void setDebugVisuals(boolean value) {
		debugVisuals = value;
	}
}
