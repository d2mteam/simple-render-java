#version 330 core
// Smooths the ambient occlusion and darkens the scene with it: the result is multiplied onto the image.
#include "scene_depth.glsl"

uniform sampler2D uOcclusion; // from ssao.frag
uniform int uStep;
uniform float uStrength;

out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    fragColor = vec4(1.0);
    if (texelFetch(uSceneDepth, pixel, 0).r == 1.0) {
        return; // background
    }
    float distance = sceneDistance(pixel);
    ivec2 last = textureSize(uOcclusion, 0) - 1;
    float sum = 1e-4;
    float total = 1e-4;
    for (int y = -1; y <= 2; y++) {
        for (int x = -1; x <= 2; x++) {
            vec2 other = texelFetch(uOcclusion, clamp(pixel / uStep + ivec2(x, y), ivec2(0), last), 0).rg;
            // Only what lies on the same surface, or the shade would bleed over edges.
            float weight = max(1.0 - abs(other.y - distance) / (0.05 * distance), 0.0);
            sum += other.x * weight;
            total += weight;
        }
    }
    fragColor.rgb = vec3(pow(sum / total, uStrength));
}
