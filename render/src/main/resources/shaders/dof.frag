#version 330 core
// Depth of field: collects for every pixel the light that the lens spreads over it from around.
#include "scene_depth.glsl"
#include "dof_blur_radius.glsl"

const int SAMPLES = 48;
const float GOLDEN_ANGLE = 2.39996; // spreads the samples evenly over a disc

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;
uniform sampler2D uHalfSize; // from dof_prepare.frag: colour, blur radius

void main() {
    ivec2 size = textureSize(uImage, 0);
    float own = blurRadius(sceneDistance(ivec2(gl_FragCoord.xy)));
    float smallest = uBlur / sqrt(float(SAMPLES)); // radius of the area that one sample stands for

    vec4 sum = vec4(texture(uHalfSize, vTexCoord).rgb, 1.0) * 0.01;
    for (int i = 0; i < SAMPLES; i++) {
        float away = sqrt((float(i) + 0.5) / float(SAMPLES)) * uBlur;
        float angle = float(i) * GOLDEN_ANGLE;
        vec2 offset = vec2(cos(angle), sin(angle)) * away * vec2(float(size.y) / float(size.x), 1.0);
        vec4 other = texture(uHalfSize, vTexCoord + offset);
        // Things behind do not spread over a sharper one in front of them.
        float radius = other.a > own ? min(abs(other.a), abs(own)) : abs(other.a);
        // The light of a point covers its whole disc, so the larger the disc, the less arrives here.
        float strength = smoothstep(away - smallest, away + smallest, radius)
                * smallest * smallest / max(radius * radius, smallest * smallest);
        sum += vec4(other.rgb, 1.0) * strength;
    }
    // The share of the blurred image: all of it where this pixel itself is out of focus, and as much
    // as blurred things in front cover where it is sharp.
    float blurredPixels = abs(own) * float(size.y);
    float share = max(smoothstep(0.5, 2.0, blurredPixels), min(sum.a, 1.0));
    fragColor = vec4(mix(texture(uImage, vTexCoord).rgb, sum.rgb / sum.a, share), 1.0);
}
