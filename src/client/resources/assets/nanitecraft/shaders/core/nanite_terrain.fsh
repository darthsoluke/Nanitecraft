#version 150

layout(std140) uniform NaniteView {
    vec4 cameraPos;
    vec4 lodParams;
    mat4 invViewProj;
    mat4 viewProj;
};

layout(std140) uniform NaniteClusters {
    vec4 clusterCenterRadius[1024];
    vec4 clusterParams[1024];
};

layout(std140) uniform NaniteTiles {
    ivec4 tileClusters[2048];
};

uniform sampler2D BlockDataSampler;

in vec2 texCoord;
out vec4 fragColor;

// DDA through a 16^3 cluster, returns true if hit
// On hit: outCell = hit voxel, outFace = face ID, outT = entry t, outPalette = block palette index
bool traceCluster(int ci, vec3 ro, vec3 rd, float maxT,
                  out ivec3 outCell, out int outFace, out float outT, out int outPalette) {
    vec3 origin = clusterParams[ci].xyz;
    int row = int(clusterParams[ci].w);
    vec3 lo = ro - origin;
    vec3 invD = 1.0 / rd;
    vec3 t0v = -lo * invD;
    vec3 t1v = (vec3(16.0) - lo) * invD;
    vec3 tNear = min(t0v, t1v);
    vec3 tFar = max(t0v, t1v);
    float tEntry = max(max(tNear.x, tNear.y), tNear.z);
    float tExit = min(min(tFar.x, tFar.y), tFar.z);

    if (tEntry > tExit || tExit < 0.0 || tEntry >= maxT) return false;

    float tStart = max(tEntry, 0.0);
    vec3 pos = ro + rd * tStart - origin;
    pos = clamp(pos, vec3(0.001), vec3(15.999));
    ivec3 cell = ivec3(floor(pos));
    ivec3 step = ivec3(sign(rd));
    vec3 tDelta = abs(1.0 / rd);
    vec3 tMax = tStart + ((vec3(cell) + max(vec3(step), vec3(0.0))) - pos) / rd;
    if (abs(rd.x) < 1e-8) tMax.x = 1e30;
    if (abs(rd.y) < 1e-8) tMax.y = 1e30;
    if (abs(rd.z) < 1e-8) tMax.z = 1e30;

    // Determine entry face from tNear
    int face = (tNear.x >= tNear.y && tNear.x >= tNear.z)
        ? (rd.x > 0.0 ? 1 : 0)
        : (tNear.y >= tNear.z ? (rd.y > 0.0 ? 3 : 2) : (rd.z > 0.0 ? 5 : 4));
    float tCur = tStart;

    for (int i = 0; i < 64; i++) {
        if (cell.x < 0 || cell.x > 15 || cell.y < 0 || cell.y > 15 || cell.z < 0 || cell.z > 15) break;

        int texelX = cell.x + cell.z * 16 + cell.y * 256;
        float bid = texelFetch(BlockDataSampler, ivec2(texelX, row), 0).b;
        if (bid > 0.001) {
            outCell = cell;
            outFace = face;
            outT = tCur;
            outPalette = int(bid * 255.0 + 0.5);
            return true;
        }

        if (tMax.x < tMax.y) {
            if (tMax.x < tMax.z) {
                tCur = tMax.x;
                cell.x += step.x;
                tMax.x += tDelta.x;
                face = step.x > 0 ? 1 : 0;
            } else {
                tCur = tMax.z;
                cell.z += step.z;
                tMax.z += tDelta.z;
                face = step.z > 0 ? 5 : 4;
            }
        } else {
            if (tMax.y < tMax.z) {
                tCur = tMax.y;
                cell.y += step.y;
                tMax.y += tDelta.y;
                face = step.y > 0 ? 3 : 2;
            } else {
                tCur = tMax.z;
                cell.z += step.z;
                tMax.z += tDelta.z;
                face = step.z > 0 ? 5 : 4;
            }
        }
    }
    return false;
}

void main() {
    vec2 ndc = texCoord * 2.0 - 1.0;
    vec4 nearPt = invViewProj * vec4(ndc, -1.0, 1.0);
    vec4 farPt  = invViewProj * vec4(ndc,  1.0, 1.0);
    nearPt /= nearPt.w;
    farPt  /= farPt.w;
    vec3 rd = normalize(farPt.xyz - nearPt.xyz);
    vec3 ro = cameraPos.xyz;

    // Tile lookup
    ivec2 tile = clamp(ivec2(texCoord * 32.0), ivec2(0), ivec2(31));
    int tileIdx = (tile.y * 32 + tile.x) * 2;
    ivec4 tileCI0 = tileClusters[tileIdx];
    ivec4 tileCI1 = tileClusters[tileIdx + 1];

    float bestT = 1e30;
    ivec3 bestCell;
    int bestFace = -1;
    int bestPalette = 0;
    int bestCluster = -1;

    // Test up to 8 clusters from tile
    for (int s = 0; s < 8; s++) {
        int ci = s < 4 ? tileCI0[s] : tileCI1[s - 4];
        if (ci < 0) continue;
        ivec3 hCell; int hFace; float hT; int hPal;
        if (traceCluster(ci, ro, rd, bestT, hCell, hFace, hT, hPal)) {
            bestT = hT;
            bestCell = hCell;
            bestFace = hFace;
            bestPalette = hPal;
            bestCluster = ci;
        }
    }

    if (bestCluster < 0) {
        fragColor = vec4(0.0);
        gl_FragDepth = 1.0;
        return;
    }

    // Compute face UV from hit position
    vec3 origin = clusterParams[bestCluster].xyz;
    vec3 hitPos = ro + rd * bestT - origin;
    vec2 faceUV;
    int f = bestFace;
    if (f == 0 || f == 1) faceUV = vec2(fract(hitPos.z), fract(hitPos.y));
    else if (f == 2 || f == 3) faceUV = vec2(fract(hitPos.x), fract(hitPos.z));
    else faceUV = vec2(fract(hitPos.x), fract(hitPos.y));
    if (f < 0) faceUV = vec2(0.5);

    // Encode vis buffer: R=palette/255, G=faceUV.x, B=faceUV.y, A=(face+0.5)/6
    fragColor = vec4(
        float(bestPalette) / 255.0,
        faceUV.x,
        faceUV.y,
        (float(max(bestFace, 0)) + 0.5) / 6.0
    );
    vec4 clipPos = viewProj * vec4(rd * bestT, 1.0);
    gl_FragDepth = (clipPos.z / clipPos.w) * 0.5 + 0.5;
}
