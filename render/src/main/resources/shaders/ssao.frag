#version 330 core
// Ambient occlusion: how much of the light from all around is kept off by nearby surfaces. It looks
// for points around a pixel that rise above its surface. The method is described in "Scalable
// Ambient Obscurance" (McGuire, Mara, Luebke 2012).
#include "scene_depth.glsl"

const int SAMPLES = 16;
const float TURNS = 7.0; // the samples lie on a spiral
const float INTENSITY = 2.0;

uniform int uStep; // size of a pixel of this image in pixels of the scene
uniform float uRadius; // in world units

out vec2 fragColor; // x: 1 = open, 0 = enclosed; y: distance from the camera

/** From the two neighbours that differ least in depth, because the others may belong to another object. */
vec3 surfaceNormal(ivec2 pixel, vec3 position) {
    vec3 right = scenePosition(pixel + ivec2(1, 0)) - position;
    vec3 left = position - scenePosition(pixel - ivec2(1, 0));
    vec3 up = scenePosition(pixel + ivec2(0, 1)) - position;
    vec3 down = position - scenePosition(pixel - ivec2(0, 1));
    return normalize(cross(abs(right.z) < abs(left.z) ? right : left, abs(up.z) < abs(down.z) ? up : down));
}

void main() {
    ivec2 cell = ivec2(gl_FragCoord.xy);
    ivec2 size = textureSize(uSceneDepth, 0);
    ivec2 pixel = clamp(cell * uStep, ivec2(1), size - 2); // not at the border, so it has all neighbours
    vec3 position = scenePosition(pixel);
    float distance = -position.z;
    fragColor = vec2(1.0, distance);
    if (texelFetch(uSceneDepth, pixel, 0).r == 1.0) {
        return; // background
    }
    vec3 normal = surfaceNormal(pixel, position);

    // Turned differently for each pixel of a 4x4 block; the blur afterwards averages exactly one block.
    float turn = float((cell.x & 1) * 8 + (cell.y & 1) * 4 + (cell.x & 2) + (cell.y >> 1 & 1)) / 16.0;
    float pixelRadius = min(uRadius * uProjection[1][1] * 0.5 / distance, 0.3) * float(size.y);
    float blocked = 0.0;
    for (int i = 0; i < SAMPLES; i++) {
        float t = (float(i) + 0.5) / float(SAMPLES);
        float angle = (t * TURNS + turn) * 6.2832;
        ivec2 other = pixel + ivec2(round(vec2(cos(angle), sin(angle)) * t * pixelRadius));
        vec3 toOther = (scenePosition(clamp(other, ivec2(0), size - 1)) - position) / uRadius;
        float squared = dot(toOther, toOther);
        float nearness = max(1.0 - squared, 0.0);
        float height = max(dot(toOther, normal) - 0.03, 0.0); // the margin hides rounding errors in the depth
        blocked += nearness * nearness * nearness * height / (squared + 0.01);
    }
    fragColor.x = max(1.0 - blocked * INTENSITY / float(SAMPLES), 0.0);
}
