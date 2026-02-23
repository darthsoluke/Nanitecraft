package com.nanitecraft.nanite.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import com.mojang.blaze3d.platform.NativeImage;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class NaniteGpuResources {
	private static final Logger LOGGER = LoggerFactory.getLogger("NaniteCraft");
	private static final int MAX_CLUSTERS = 1024;
	private static final int TILE_SIZE = 32;
	private static final int TILE_COUNT = TILE_SIZE * TILE_SIZE;
	private static final float SECTION_RADIUS = 13.9f;
	private static final boolean DEBUG_FORCE_TILES = false;

	// GPU buffers
	private static GpuBuffer viewBuffer;
	private static GpuBuffer clusterBuffer;
	private static GpuBuffer tileBuffer;
	private static GpuBuffer materialBuffer;

	// Block data texture: 4096 wide (16*16*16 blocks per row) x 1024 tall (max clusters)
	private static DynamicTexture blockDataTexture;
	private static NativeImage blockDataImage;

	// CPU-side cluster data
	private static final float[] clusterCenters = new float[MAX_CLUSTERS * 4];
	private static final float[] clusterParams = new float[MAX_CLUSTERS * 4];
	private static int clusterCount;

	// Visibility
	private static int visibleCount;
	private static final int[] visibleIndices = new int[MAX_CLUSTERS];
	private static long lastDiagLog;
	private static int lastNonEmptyTiles;

	// Material palette
	private static final int[] paletteBlockIds = new int[256];
	private static int paletteSize;

	// Section cache: packed section pos → texture row (avoids re-uploading block data)
	private static final java.util.HashMap<Long, Integer> sectionRowCache = new java.util.HashMap<>();
	private static final float[] tempCenters = new float[MAX_CLUSTERS * 4];
	private static final float[] tempParams = new float[MAX_CLUSTERS * 4];

	// Logging throttle
	private static volatile long lastLogNanos;

	private NaniteGpuResources() {}

	static void initialize() {
		if (viewBuffer != null) return;

		// View buffer: cameraPos(vec4) + lodParams(vec4) + invViewProj(mat4) + viewProj(mat4)
		Std140SizeCalculator viewCalc = new Std140SizeCalculator();
		viewCalc.putVec4();
		viewCalc.putVec4();
		viewCalc.putMat4f();
		viewCalc.putMat4f();
		viewBuffer = RenderSystem.getDevice().createBuffer(
			() -> "Nanite View", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, viewCalc.get());

		// Cluster buffer: centerRadius[1024] + params[1024] (contiguous arrays)
		Std140SizeCalculator clusterCalc = new Std140SizeCalculator();
		for (int i = 0; i < MAX_CLUSTERS * 2; i++) clusterCalc.putVec4();
		clusterBuffer = RenderSystem.getDevice().createBuffer(
			() -> "Nanite Clusters", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, clusterCalc.get());

		// Tile buffer: ivec4[TILE_COUNT*2] — up to 8 cluster indices per tile
		Std140SizeCalculator tileCalc = new Std140SizeCalculator();
		for (int i = 0; i < TILE_COUNT * 2; i++) tileCalc.putIVec4();
		tileBuffer = RenderSystem.getDevice().createBuffer(
			() -> "Nanite Tiles", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, tileCalc.get());

		// Material buffer: vec4[256] — atlas UV bounds per palette entry
		Std140SizeCalculator matCalc = new Std140SizeCalculator();
		for (int i = 0; i < 256; i++) matCalc.putVec4();
		materialBuffer = RenderSystem.getDevice().createBuffer(
			() -> "Nanite Materials", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, matCalc.get());

		// Block data texture
		blockDataImage = new NativeImage(4096, MAX_CLUSTERS, true);
		blockDataTexture = new DynamicTexture(() -> "Nanite BlockData", blockDataImage);

		clearTiles();
	}

	static GpuBuffer getViewBuffer() { return viewBuffer; }
	static GpuBuffer getClusterBuffer() { return clusterBuffer; }
	static GpuBuffer getTileBuffer() { return tileBuffer; }
	static GpuBuffer getMaterialBuffer() { return materialBuffer; }

	static GpuTextureView getBlockDataView() {
		return blockDataTexture != null ? blockDataTexture.getTextureView() : null;
	}

	static void updateView(float camX, float camY, float camZ, float maxDist, Matrix4f invViewProj, Matrix4f viewProj) {
		if (viewBuffer == null) return;
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView mapped = encoder.mapBuffer(viewBuffer, false, true)) {
			Std140Builder b = Std140Builder.intoBuffer(mapped.data());
			b.putVec4(camX, camY, camZ, 0.0f);
			b.putVec4(maxDist, 0.0f, 0.0f, 0.0f);
			b.putMat4f(invViewProj);
			b.putMat4f(viewProj);
		}
	}

	private static void clearTiles() {
		if (tileBuffer == null) return;
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView mapped = encoder.mapBuffer(tileBuffer, false, true)) {
			Std140Builder b = Std140Builder.intoBuffer(mapped.data());
			for (int i = 0; i < TILE_COUNT * 2; i++) b.putIVec4(-1, -1, -1, -1);
		}
	}

	static boolean updateClustersFromWorld(ClientLevel level, float camX, float camY, float camZ,
			float renderDist, float screenScale) {
		if (clusterBuffer == null || level == null || blockDataImage == null) return false;

		int camCX = SectionPos.blockToSectionCoord((int) Math.floor(camX));
		int camCZ = SectionPos.blockToSectionCoord((int) Math.floor(camZ));
		int radiusChunks = Math.max(2, (int) Math.ceil(renderDist / 16.0f));
		float maxDist2 = renderDist * renderDist;

		// Palette is persistent — only init slot 0 once
		if (paletteSize == 0) {
			paletteSize = 1;
			paletteBlockIds[0] = BuiltInRegistries.BLOCK.getId(Blocks.AIR);
		}

		int count = 0;
		boolean textureChanged = false;
		java.util.HashSet<Long> usedKeys = new java.util.HashSet<>();
		// Collect cached rows to avoid conflicts
		java.util.HashSet<Integer> reservedRows = new java.util.HashSet<>(sectionRowCache.values());
		int nextFreeRow = 0;

		for (int dz = -radiusChunks; dz <= radiusChunks && count < MAX_CLUSTERS; dz++) {
			for (int dx = -radiusChunks; dx <= radiusChunks && count < MAX_CLUSTERS; dx++) {
				LevelChunk chunk = level.getChunkSource().getChunk(camCX + dx, camCZ + dz, ChunkStatus.FULL, false);
				if (chunk == null) continue;

				int minBlockX = chunk.getPos().getMinBlockX();
				int minBlockZ = chunk.getPos().getMinBlockZ();
				LevelChunkSection[] sections = chunk.getSections();

				for (int s = 0; s < sections.length && count < MAX_CLUSTERS; s++) {
					LevelChunkSection section = sections[s];
					if (section == null || section.hasOnlyAir()) continue;

					int sectionY = chunk.getSectionYFromSectionIndex(s);
					float originX = minBlockX;
					float originY = sectionY * 16.0f;
					float originZ = minBlockZ;
					float cx = originX + 8.0f;
					float cy = originY + 8.0f;
					float cz = originZ + 8.0f;

					float ddx = cx - camX, ddy = cy - camY, ddz = cz - camZ;
					float d2 = ddx * ddx + ddy * ddy + ddz * ddz;
					if (d2 > maxDist2) continue;

					int idx = count;
					long key = SectionPos.asLong(
						SectionPos.blockToSectionCoord(minBlockX),
						sectionY,
						SectionPos.blockToSectionCoord(minBlockZ));
					usedKeys.add(key);

					Integer cachedRow = sectionRowCache.get(key);
					int row;
					if (cachedRow != null) {
						row = cachedRow;
					} else {
						// Find a free row that doesn't conflict with cached rows
						while (nextFreeRow < MAX_CLUSTERS && reservedRows.contains(nextFreeRow)) nextFreeRow++;
						if (nextFreeRow >= MAX_CLUSTERS) break;
						row = nextFreeRow++;
						reservedRows.add(row);
						fillBlockDataRow(section, row);
						sectionRowCache.put(key, row);
						textureChanged = true;
					}

					int base = idx * 4;
					tempCenters[base] = cx;
					tempCenters[base + 1] = cy;
					tempCenters[base + 2] = cz;
					tempCenters[base + 3] = SECTION_RADIUS;
					tempParams[base] = originX;
					tempParams[base + 1] = originY;
					tempParams[base + 2] = originZ;
					tempParams[base + 3] = (float) row;
					count++;
				}
			}
		}

		// Evict stale cache entries
		sectionRowCache.keySet().retainAll(usedKeys);

		if (count == 0) return false;
		clusterCount = count;

		// Upload cluster buffer (contiguous: all centers, then all params)
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView mapped = encoder.mapBuffer(clusterBuffer, false, true)) {
			Std140Builder b = Std140Builder.intoBuffer(mapped.data());
			for (int i = 0; i < MAX_CLUSTERS; i++) {
				int base = i * 4;
				if (i < count) {
					clusterCenters[base] = tempCenters[base];
					clusterCenters[base+1] = tempCenters[base+1];
					clusterCenters[base+2] = tempCenters[base+2];
					clusterCenters[base+3] = tempCenters[base+3];
				} else {
					clusterCenters[base] = camX;
					clusterCenters[base+1] = camY;
					clusterCenters[base+2] = camZ;
					clusterCenters[base+3] = 0.0f;
				}
				b.putVec4(clusterCenters[base], clusterCenters[base+1], clusterCenters[base+2], clusterCenters[base+3]);
			}
			for (int i = 0; i < MAX_CLUSTERS; i++) {
				int base = i * 4;
				if (i < count) {
					clusterParams[base] = tempParams[base];
					clusterParams[base+1] = tempParams[base+1];
					clusterParams[base+2] = tempParams[base+2];
					clusterParams[base+3] = tempParams[base+3];
				} else {
					clusterParams[base] = 0; clusterParams[base+1] = 0;
					clusterParams[base+2] = 0; clusterParams[base+3] = 0;
				}
				b.putVec4(clusterParams[base], clusterParams[base+1], clusterParams[base+2], clusterParams[base+3]);
			}
		}

		// Upload block data texture only if changed
		if (textureChanged) blockDataTexture.upload();

		// Log periodically
		long now = System.nanoTime();
		if (now - lastLogNanos > 2_000_000_000L) {
			lastLogNanos = now;
			LOGGER.info("Clusters: {}, palette: {}, visible: {}, tiles: {}", count, paletteSize, visibleCount, lastNonEmptyTiles);
		}

		return true;
	}

	private static void fillBlockDataRow(LevelChunkSection section, int row) {
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					BlockState state = section.getBlockState(x, y, z);
					int paletteIdx = 0;
					if (!state.isAir() && state.isSolidRender()) {
						int blockId = BuiltInRegistries.BLOCK.getId(state.getBlock());
						paletteIdx = getOrAddPaletteIndex(blockId);
					}
					int texelX = x + z * 16 + y * 256;
					int v = paletteIdx & 0xFF;
					blockDataImage.setPixel(texelX, row, 0xFF000000 | (v << 16) | (v << 8) | v);
				}
			}
		}
	}

	private static int getOrAddPaletteIndex(int blockId) {
		for (int i = 0; i < paletteSize; i++) {
			if (paletteBlockIds[i] == blockId) return i;
		}
		if (paletteSize < 256) {
			paletteBlockIds[paletteSize] = blockId;
			return paletteSize++;
		}
		return 0;
	}

	static void updateVisibleWithFrustum(Frustum frustum, Matrix4f viewProj,
			float camX, float camY, float camZ, float maxDist) {
		visibleCount = 0;
		int frustumCulled = 0, distCulled = 0;
		for (int i = 0; i < clusterCount; i++) {
			int base = i * 4;
			float cx = clusterCenters[base], cy = clusterCenters[base+1], cz = clusterCenters[base+2];
			float r = clusterCenters[base+3];
			if (r <= 0) continue;
			float dx = cx - camX, dy = cy - camY, dz = cz - camZ;
			if (dx*dx + dy*dy + dz*dz > maxDist * maxDist) { distCulled++; continue; }
			AABB bounds = new AABB(cx-r, cy-r, cz-r, cx+r, cy+r, cz+r);
			if (frustum != null && !frustum.isVisible(bounds)) { frustumCulled++; continue; }
			if (visibleCount < MAX_CLUSTERS) {
				visibleIndices[visibleCount++] = i;
			}
		}
		updateTiles(viewProj, camX, camY, camZ, maxDist);

		// Diagnostic: log every 2 seconds
		long now = System.currentTimeMillis();
		if (now - lastDiagLog > 2000) {
			lastDiagLog = now;
			// Sample first visible cluster projection
			String sample = "";
			if (visibleCount > 0 && viewProj != null) {
				int ci = visibleIndices[0];
				int b = ci * 4;
				float cx2 = clusterCenters[b]-camX, cy2 = clusterCenters[b+1]-camY, cz2 = clusterCenters[b+2]-camZ;
				float cw2 = viewProj.m03()*cx2 + viewProj.m13()*cy2 + viewProj.m23()*cz2 + viewProj.m33();
				float nx = (viewProj.m00()*cx2 + viewProj.m10()*cy2 + viewProj.m20()*cz2 + viewProj.m30()) / cw2;
				float ny = (viewProj.m01()*cx2 + viewProj.m11()*cy2 + viewProj.m21()*cz2 + viewProj.m31()) / cw2;
				sample = String.format(" sample[%d] ndc=(%.2f,%.2f) cw=%.1f", ci, nx, ny, cw2);
			}
			LOGGER.info("visible={} frustumCulled={} distCulled={} tiles={}/{}{}",
				visibleCount, frustumCulled, distCulled, lastNonEmptyTiles, TILE_COUNT, sample);
		}
	}

	private static void updateTiles(Matrix4f viewProj, float camX, float camY, float camZ, float maxDist) {
		if (DEBUG_FORCE_TILES && tileBuffer != null) {
			int cameraCluster = -1;
			for (int i = 0; i < clusterCount; i++) {
				int base = i * 4;
				float ox = clusterParams[base];
				float oy = clusterParams[base + 1];
				float oz = clusterParams[base + 2];
				if (camX >= ox && camX < ox + 16.0f
					&& camY >= oy && camY < oy + 16.0f
					&& camZ >= oz && camZ < oz + 16.0f) {
					cameraCluster = i;
					break;
				}
			}

			int[] nearest = new int[] {-1, -1, -1, -1};
			float[] nearestDist = new float[] {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
			for (int i = 0; i < clusterCount; i++) {
				int base = i * 4;
				float r = clusterCenters[base + 3];
				if (r <= 0.0f) continue;
				float dx = clusterCenters[base] - camX;
				float dy = clusterCenters[base + 1] - camY;
				float dz = clusterCenters[base + 2] - camZ;
				float d2 = dx * dx + dy * dy + dz * dz;
				for (int s = 0; s < 4; s++) {
					if (d2 < nearestDist[s]) {
						for (int j = 3; j > s; j--) {
							nearestDist[j] = nearestDist[j - 1];
							nearest[j] = nearest[j - 1];
						}
						nearestDist[s] = d2;
						nearest[s] = i;
						break;
					}
				}
			}
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			try (GpuBuffer.MappedView mapped = encoder.mapBuffer(tileBuffer, false, true)) {
				Std140Builder b = Std140Builder.intoBuffer(mapped.data());
				for (int i = 0; i < TILE_COUNT; i++) {
					if (cameraCluster >= 0) {
						b.putIVec4(cameraCluster, cameraCluster, cameraCluster, cameraCluster);
						b.putIVec4(cameraCluster, cameraCluster, cameraCluster, cameraCluster);
					} else {
						b.putIVec4(nearest[0], nearest[1], nearest[2], nearest[3]);
						b.putIVec4(-1, -1, -1, -1);
					}
				}
			}
			if (cameraCluster >= 0) {
				LOGGER.info("Debug: camera inside cluster {}", cameraCluster);
			}
			lastNonEmptyTiles = TILE_COUNT;
			return;
		}

		if (tileBuffer == null || viewProj == null || visibleCount <= 0) {
			clearTiles();
			lastNonEmptyTiles = 0;
			return;
		}

		// Each tile stores up to 8 cluster indices sorted by depth (closest first)
		int[] tiles = new int[TILE_COUNT * 8];
		float[][] tileDepths = new float[TILE_COUNT][8];
		for (int i = 0; i < TILE_COUNT; i++) {
			for (int s = 0; s < 8; s++) {
				tiles[i*8+s] = -1;
				tileDepths[i][s] = Float.MAX_VALUE;
			}
		}

		float focalY = (float) Math.sqrt(
			viewProj.m01()*viewProj.m01() + viewProj.m11()*viewProj.m11() + viewProj.m21()*viewProj.m21());

		for (int vi = 0; vi < visibleCount; vi++) {
			int ci = visibleIndices[vi];
			int cBase = ci * 4;
			float cx = clusterCenters[cBase]-camX, cy = clusterCenters[cBase+1]-camY, cz = clusterCenters[cBase+2]-camZ;
			float radius = clusterCenters[cBase+3];

			float cw = viewProj.m03()*cx + viewProj.m13()*cy + viewProj.m23()*cz + viewProj.m33();
			if (cw <= 0.001f) continue;

			float ndcX = (viewProj.m00()*cx + viewProj.m10()*cy + viewProj.m20()*cz + viewProj.m30()) / cw;
			float ndcY = (viewProj.m01()*cx + viewProj.m11()*cy + viewProj.m21()*cz + viewProj.m31()) / cw;
			float sx = ndcX * 0.5f + 0.5f;
			float sy = ndcY * 0.5f + 0.5f;
			float rTile = radius * focalY * 1.5f / (cw * 2.0f);

			float depth = (float) Math.sqrt(cx*cx + cy*cy + cz*cz);

			int txMin = Math.max(0, Math.min((int)((sx-rTile)*TILE_SIZE), TILE_SIZE-1));
			int txMax = Math.max(0, Math.min((int)((sx+rTile)*TILE_SIZE), TILE_SIZE-1));
			int tyMin = Math.max(0, Math.min((int)((sy-rTile)*TILE_SIZE), TILE_SIZE-1));
			int tyMax = Math.max(0, Math.min((int)((sy+rTile)*TILE_SIZE), TILE_SIZE-1));

			for (int ty = tyMin; ty <= tyMax; ty++) {
				for (int tx = txMin; tx <= txMax; tx++) {
					int tile = ty * TILE_SIZE + tx;
					// Insert into sorted list (up to 4 entries, closest first)
					insertTileCluster(tiles, tileDepths[tile], tile, ci, depth);
				}
			}
		}

		int nonEmptyTiles = 0;
		for (int i = 0; i < TILE_COUNT; i++) {
			if (tiles[i * 8] >= 0) nonEmptyTiles++;
		}
		lastNonEmptyTiles = nonEmptyTiles;

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView mapped = encoder.mapBuffer(tileBuffer, false, true)) {
			Std140Builder b = Std140Builder.intoBuffer(mapped.data());
			for (int i = 0; i < TILE_COUNT; i++) {
				int base = i * 8;
				b.putIVec4(tiles[base], tiles[base+1], tiles[base+2], tiles[base+3]);
				b.putIVec4(tiles[base+4], tiles[base+5], tiles[base+6], tiles[base+7]);
			}
		}
	}

	private static void insertTileCluster(int[] tiles, float[] depths, int tile, int clusterIdx, float depth) {
		int base = tile * 8;
		for (int slot = 0; slot < 8; slot++) {
			if (depth < depths[slot]) {
				for (int j = 7; j > slot; j--) {
					tiles[base+j] = tiles[base+j-1];
					depths[j] = depths[j-1];
				}
				tiles[base+slot] = clusterIdx;
				depths[slot] = depth;
				return;
			}
		}
	}

	static void updateMaterialsFromWorld(ClientLevel level) {
		if (materialBuffer == null || level == null) return;
		BlockRenderDispatcher renderer = Minecraft.getInstance().getBlockRenderer();
		TextureAtlasSprite stone = renderer.getBlockModel(Blocks.STONE.defaultBlockState()).particleIcon();
		float[] uvs = new float[256 * 4];
		// Default all slots to stone texture
		for (int i = 0; i < 256; i++) {
			uvs[i*4] = stone.getU0(); uvs[i*4+1] = stone.getV0();
			uvs[i*4+2] = stone.getU1(); uvs[i*4+3] = stone.getV1();
		}
		// Fill actual palette entries
		for (int i = 1; i < paletteSize; i++) {
			BlockState state = BuiltInRegistries.BLOCK.byId(paletteBlockIds[i]).defaultBlockState();
			TextureAtlasSprite sprite = renderer.getBlockModel(state).particleIcon();
			uvs[i*4] = sprite.getU0(); uvs[i*4+1] = sprite.getV0();
			uvs[i*4+2] = sprite.getU1(); uvs[i*4+3] = sprite.getV1();
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView mapped = encoder.mapBuffer(materialBuffer, false, true)) {
			Std140Builder b = Std140Builder.intoBuffer(mapped.data());
			for (int i = 0; i < 256; i++) {
				b.putVec4(uvs[i*4], uvs[i*4+1], uvs[i*4+2], uvs[i*4+3]);
			}
		}
	}
}
