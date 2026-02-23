#version 150

uniform sampler2D Sampler0;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec4 vis = texture(Sampler0, texCoord);
    if (vis.a < 0.01) discard;
    int paletteIdx = int(vis.r * 255.0 + 0.5);
    int faceId = int(vis.a * 6.0);
    float hue = fract(paletteIdx * 0.37);
    float r = hue;
    float g = fract(paletteIdx * 0.61);
    float b = fract(paletteIdx * 0.73);
    float shade = faceId == 2 ? 1.0 : faceId == 3 ? 0.5 : faceId < 2 ? 0.8 : 0.6;
    fragColor = vec4(r * shade, g * shade, b * shade, 1.0);
}
