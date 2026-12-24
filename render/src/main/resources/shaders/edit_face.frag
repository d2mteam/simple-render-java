#version 330 core
// Tints the selected faces of the edited mesh.
#include "scene_depth.glsl"

const vec4 TINT = vec4(1.0, 0.55, 0.1, 0.28);

in float vDistance;

out vec4 fragColor;

void main() {
    // The same surface is already in the depth image, so only rounding errors have to be allowed for.
    float tolerance = vDistance * 0.001 + fwidth(vDistance);
    if (vDistance > sceneDistance(ivec2(gl_FragCoord.xy)) + tolerance) {
        discard;
    }
    fragColor = vec4(TINT.rgb * TINT.a, TINT.a);
}
