#version 330 core
// Draws one particle over the scene.
#include "scene_depth.glsl"
#include "noise.glsl"

// EmitterSettings.Look
const int SOFT = 0;
const int SMOKE = 1;
const int STREAK = 2;

uniform int uLook;

in vec2 vCorner;
in float vDistance;
flat in vec4 vColor;
flat in float vRadius;
flat in float vAge;
flat in float vSeed;

out vec4 fragColor;

/** A cloudy puff with ragged edges. Every particle shows another part of the noise and slowly turns. */
float smoke() {
    float angle = vSeed * 6.28 + (vSeed - 0.5) * 3.0 * vAge;
    vec2 p = mat2(cos(angle), sin(angle), -sin(angle), cos(angle)) * vCorner * 1.7 + vSeed * 91.0;
    float cloud = smoothNoise(p) * 0.55 + smoothNoise(p * 2.1 + 7.0) * 0.3 + smoothNoise(p * 4.3 + 3.0) * 0.15;
    return smoothstep(0.25, 1.0, (1.0 - length(vCorner)) * 0.9 + cloud * 0.75 - 0.1) * smoothstep(1.0, 0.6, length(vCorner));
}

float shape() {
    float r = length(vCorner);
    if (uLook == SOFT) {
        float glow = max(1.0 - r * r, 0.0);
        return glow * glow;
    }
    if (uLook == SMOKE) {
        return smoke();
    }
    if (uLook == STREAK) {
        return (1.0 - vCorner.x * vCorner.x) * smoothstep(-1.0, 0.8, vCorner.y);
    }
    return 1.0 - smoothstep(1.0 - fwidth(r) * 1.5, 1.0, r); // FLAKE
}

void main() {
    // Fades out where it cuts through a surface, and right in front of the camera.
    float room = min(sceneDistance(ivec2(gl_FragCoord.xy)) - vDistance, vDistance);
    if (room <= 0.0) {
        discard;
    }
    fragColor = vec4(vColor.rgb, vColor.a * shape() * min(room / vRadius, 1.0));
}
