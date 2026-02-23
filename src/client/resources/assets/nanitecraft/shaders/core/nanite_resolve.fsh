#version 150

uniform sampler2D Sampler0;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec4 vis = texture(Sampler0, texCoord);
    if (vis.a < 0.5) discard;
    float clusterId = vis.r * 255.0;
    int materialId = int(vis.b * 255.0 + 0.5);
    float lod = clamp(vis.g, 0.0, 1.0);
    float hue = fract(materialId * 0.37);
    float r = hue;
    float g = mix(hue, 1.0, lod);
    float b = fract(materialId * 0.73);
    float brightness = 0.7 + fract(clusterId * 0.13) * 0.3;
    fragColor = vec4(r, g, b, 1.0) * brightness;
}
