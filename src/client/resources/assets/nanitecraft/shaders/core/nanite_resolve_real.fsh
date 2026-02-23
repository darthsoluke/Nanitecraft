#version 150

uniform sampler2D Sampler0;
uniform sampler2D AtlasSampler;
uniform sampler2D DepthSampler;

layout(std140) uniform NaniteMaterials {
    vec4 materialParams[256];
};

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 vis = texture(Sampler0, texCoord);
    if (vis.a < 0.01) discard;

    int paletteIdx = int(vis.r * 255.0 + 0.5);
    vec2 faceUV = vis.gb;
    int faceId = int(vis.a * 6.0);

    // Look up atlas UV bounds for this block
    vec4 bounds = materialParams[paletteIdx];
    // Inset by half texel to prevent atlas bleeding
    vec2 spriteSize = bounds.zw - bounds.xy;
    vec2 halfTexel = spriteSize / 32.0;
    vec2 atlasUV = mix(bounds.xy + halfTexel, bounds.zw - halfTexel, faceUV);
    vec4 texColor = textureLod(AtlasSampler, atlasUV, 0.0);

    // Face shading
    float shade = 1.0;
    if (faceId == 2) shade = 1.0;       // +Y top
    else if (faceId == 3) shade = 0.5;  // -Y bottom
    else if (faceId == 0 || faceId == 1) shade = 0.8; // +/-X
    else shade = 0.6;                    // +/-Z

    fragColor = vec4(texColor.rgb * shade, 1.0);
    gl_FragDepth = texture(DepthSampler, texCoord).r;
}
