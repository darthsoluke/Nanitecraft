#version 150

layout(std140) uniform NaniteView {
    vec4 cameraPos;
    vec4 lodParams;
    mat4 invViewProj;
};

layout(std140) uniform NaniteClusters {
    vec4 clusterCenterRadius[1024];
    vec4 clusterParams[1024];
};

layout(std140) uniform NaniteTiles {
    ivec4 tileClusters[1024];
};

uniform sampler2D BlockDataSampler;

in vec2 texCoord;
out vec4 fragColor;

int fetchBlock(int clusterIdx, ivec3 cell) {
    float row = clusterParams[clusterIdx].w;
    int texelX = cell.x + cell.z * 16 + cell.y * 256;
    // NativeImage stores pixels as ABGR; we write ARGB -> ABGR, so palette index lands in blue.
    return int(texelFetch(BlockDataSampler, ivec2(texelX, int(row)), 0).b * 255.0 + 0.5);
}

void main() {
    int tx = clamp(int(floor(texCoord.x * 32.0)), 0, 31);
    int ty = clamp(int(floor(texCoord.y * 32.0)), 0, 31);
    ivec4 tileData = tileClusters[tx + ty * 32];

    const bool DEBUG_TILES = false;
    // Hard override: prove this pass can write to vis buffer.
    const bool DEBUG_CONSTANT = false;
    if (DEBUG_CONSTANT) {
        fragColor = vec4(0.2, 0.7, 0.2, 1.0);
        gl_FragDepth = 0.5;
        return;
    }
    if (DEBUG_TILES) {
        if (tileData.x >= 0 || tileData.y >= 0 || tileData.z >= 0 || tileData.w >= 0) {
            fragColor = vec4(1.0, 0.0, 0.0, 1.0);
            gl_FragDepth = 0.5;
            return;
        }
        discard;
    }

    // Reconstruct world-space ray
    vec2 ndc = texCoord * 2.0 - 1.0;
    vec4 fp = invViewProj * vec4(ndc, 1.0, 1.0);
    vec3 ro = cameraPos.xyz;
    vec3 rd = normalize((fp.xyz / fp.w) - ro);

    float bestDepth = 1e30;
    int bestPalette = 0;
    int bestFace = 0;
    vec2 bestFaceUV = vec2(0.0);
    const bool DEBUG_FORCE_SOLID = true;
    bool anyCluster = false;
    bool anyAabbHit = false;
    bool anyHit = false;

    // Iterate up to 4 clusters per tile
    for (int c = 0; c < 4; c++) {
        int ci = tileData[c];
        if (ci < 0) break;
        anyCluster = true;
        vec3 origin = clusterParams[ci].xyz;
        vec3 lo = ro - origin; // ray origin in local [0,16] space

        // Ray-AABB [0,16]^3
        vec3 invD = 1.0 / rd;
        vec3 t0 = -lo * invD;
        vec3 t1 = (vec3(16.0) - lo) * invD;
        vec3 tNear = min(t0, t1);
        vec3 tFar = max(t0, t1);
        float tEntry = max(max(tNear.x, tNear.y), tNear.z);
        float tExit = min(min(tFar.x, tFar.y), tFar.z);
        bool aabbHit = !(tEntry > tExit || tExit < 0.0);
        if (!aabbHit) continue;
        anyAabbHit = true;
        tEntry = max(tEntry, 0.001);

        // Start DDA
        vec3 pos = lo + rd * tEntry;
        pos = clamp(pos, vec3(0.001), vec3(15.999));
        ivec3 cell = ivec3(floor(pos));
        ivec3 step = ivec3(sign(rd));
        vec3 tDelta = abs(invD);
        vec3 tMax;
        tMax.x = (float(cell.x + (step.x > 0 ? 1 : 0)) - pos.x) * invD.x;
        tMax.y = (float(cell.y + (step.y > 0 ? 1 : 0)) - pos.y) * invD.y;
        tMax.z = (float(cell.z + (step.z > 0 ? 1 : 0)) - pos.z) * invD.z;
        tMax = abs(tMax);

        // Initial face from entry
        int face = tNear.x >= tNear.y && tNear.x >= tNear.z ? (step.x > 0 ? 1 : 0)
                 : tNear.y >= tNear.z ? (step.y > 0 ? 3 : 2)
                 : (step.z > 0 ? 5 : 4);

        for (int i = 0; i < 48; i++) {
            if (any(lessThan(cell, ivec3(0))) || any(greaterThan(cell, ivec3(15)))) break;

            int pid = DEBUG_FORCE_SOLID ? 1 : fetchBlock(ci, cell);
            if (pid > 0) {
                anyHit = true;
                break;
            }

            // DDA step
            if (tMax.x < tMax.y && tMax.x < tMax.z) {
                cell.x += step.x; tMax.x += tDelta.x;
                face = step.x > 0 ? 1 : 0;
            } else if (tMax.y < tMax.z) {
                cell.y += step.y; tMax.y += tDelta.y;
                face = step.y > 0 ? 3 : 2;
            } else {
                cell.z += step.z; tMax.z += tDelta.z;
                face = step.z > 0 ? 5 : 4;
            }
        }
        if (anyHit) break;
    }

    // Debug colors:
    // green = DDA hit
    // yellow = AABB hit but no DDA hit
    // red = had cluster but no AABB hit
    // blue = no cluster in tile
    if (anyHit) {
        fragColor = vec4(0.0, 1.0, 0.0, 1.0);
    } else if (anyAabbHit) {
        fragColor = vec4(1.0, 1.0, 0.0, 1.0);
    } else if (anyCluster) {
        fragColor = vec4(1.0, 0.0, 0.0, 1.0);
    } else {
        fragColor = vec4(0.0, 0.0, 1.0, 1.0);
    }
    gl_FragDepth = 1.0;
    return;

    float maxDist = lodParams.x;
    fragColor = vec4(
        float(bestPalette) / 255.0,
        bestFaceUV.x,
        bestFaceUV.y,
        (float(bestFace) + 0.5) / 6.0
    );
    gl_FragDepth = 0.01 + clamp(bestDepth / maxDist, 0.0, 1.0) * 0.98;
}
