#version 330 core
// Draws one face of the cube map that the lighting is made from: the environment without its sun.
#include "cubemap.glsl"
#include "sky.glsl"

/** Tiny very bright spots (the sun in a photo) would otherwise light everything in speckles. */
uniform float uMaxRadiance;

out vec4 fragColor;

void main() {
    vec3 color = environmentRadiance(faceDirection(), false);
    float peak = max(color.r, max(color.g, color.b));
    fragColor = vec4(color * min(1.0, uMaxRadiance / max(peak, 1e-4)), 1.0);
}
