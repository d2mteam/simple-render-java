#version 330 core
// Motion blur: smears each pixel along the way it moved on the screen since the previous frame.
#include "noise.glsl"

const int SAMPLES = 12;
const float LONGEST = 0.1; // of the image

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;
uniform sampler2D uSceneDepth;
uniform mat4 uToPreviousFrame; // from screen position and depth (-1 to 1) to where that was one frame ago
uniform float uStrength;

void main() {
    vec3 now = vec3(vTexCoord, texture(uSceneDepth, vTexCoord).r) * 2.0 - 1.0;
    vec4 before = uToPreviousFrame * vec4(now, 1.0);
    vec2 movement = before.w > 0.0 ? (now.xy - before.xy / before.w) * 0.5 * uStrength : vec2(0.0);
    movement *= min(1.0, LONGEST / max(length(movement), 1e-6));

    vec3 sum = vec3(0.0);
    for (int i = 0; i < SAMPLES; i++) {
        float t = (float(i) + evenNoise(gl_FragCoord.xy)) / float(SAMPLES) - 0.5;
        sum += texture(uImage, vTexCoord + movement * t).rgb;
    }
    fragColor = vec4(sum / float(SAMPLES), 1.0);
}
