#version 330 core
// Depth of field, first step: a half size copy of the image that also holds the blur radius.
#include "scene_depth.glsl"
#include "dof_blur_radius.glsl"

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;

void main() {
    // Of the four pixels, the nearest one decides.
    ivec2 pixel = ivec2(gl_FragCoord.xy) * 2;
    ivec2 last = textureSize(uSceneDepth, 0) - 1;
    float nearest = min(
            min(sceneDistance(min(pixel, last)), sceneDistance(min(pixel + ivec2(1, 0), last))),
            min(sceneDistance(min(pixel + ivec2(0, 1), last)), sceneDistance(min(pixel + ivec2(1, 1), last))));
    fragColor = vec4(texture(uImage, vTexCoord).rgb, blurRadius(nearest));
}
