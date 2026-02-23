#version 150

uniform sampler2D Sampler0;
uniform sampler2D AtlasSampler;

layout(std140) uniform NaniteMaterials {
    vec4 materialParams[256];
};

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 vis = texture(Sampler0, texCoord);
    // Debug: show vis buffer directly (no discard).
    fragColor = vec4(vis.rgb, 1.0);
}
