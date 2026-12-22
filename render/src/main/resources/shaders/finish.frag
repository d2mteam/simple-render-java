#version 330 core
// Last step, on the finished sRGB colours: smooths jagged edges, adds film grain and rounds to 8 bits.
#include "noise.glsl"

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;
uniform bool uAntiAliasing;
uniform float uGrain; // 0 = none
uniform int uFrame;

float brightness(vec3 color) {
    return dot(color, vec3(0.299, 0.587, 0.114));
}

float brightnessAt(vec2 position) {
    return brightness(textureLod(uImage, position, 0.0).rgb);
}

/**
 * Follows an edge until the brightness on it changes. Returns how many steps away that is; `end` is
 * the brightness there, relative to `middle`.
 */
float followEdge(vec2 start, vec2 direction, float middle, float tolerance, out float end) {
    float steps = 0.0;
    for (int i = 0; i < 12; i++) {
        steps += i < 4 ? 1.0 : i < 9 ? 2.0 : 5.0;
        end = brightnessAt(start + direction * steps) - middle;
        if (abs(end) >= tolerance) {
            break;
        }
    }
    return steps;
}

/**
 * FXAA by Timothy Lottes. A slanted edge is a staircase of straight pieces. This finds the piece a
 * pixel belongs to, and moves its colour towards the other side the more, the closer the end of the
 * piece is. That turns each step into a slope.
 */
vec3 antiAliased(vec3 color) {
    vec2 pixel = 1.0 / vec2(textureSize(uImage, 0));
    float center = brightness(color);
    float up = brightnessAt(vTexCoord + vec2(0.0, pixel.y));
    float down = brightnessAt(vTexCoord - vec2(0.0, pixel.y));
    float right = brightnessAt(vTexCoord + vec2(pixel.x, 0.0));
    float left = brightnessAt(vTexCoord - vec2(pixel.x, 0.0));
    float highest = max(center, max(max(up, down), max(right, left)));
    float contrast = highest - min(center, min(min(up, down), min(right, left)));
    if (contrast < max(0.04, highest * 0.125)) {
        return color;
    }
    float upRight = brightnessAt(vTexCoord + pixel);
    float downLeft = brightnessAt(vTexCoord - pixel);
    float upLeft = brightnessAt(vTexCoord + vec2(-pixel.x, pixel.y));
    float downRight = brightnessAt(vTexCoord + vec2(pixel.x, -pixel.y));

    float changeUpDown = 2.0 * abs(up + down - 2.0 * center) + abs(upRight + downRight - 2.0 * right)
            + abs(upLeft + downLeft - 2.0 * left);
    float changeLeftRight = 2.0 * abs(right + left - 2.0 * center) + abs(upRight + upLeft - 2.0 * up)
            + abs(downRight + downLeft - 2.0 * down);
    bool horizontal = changeUpDown >= changeLeftRight;

    // One pixel across the edge, to the side with the greater difference.
    float after = horizontal ? up : right;
    float before = horizontal ? down : left;
    bool towardsAfter = abs(after - center) > abs(before - center);
    float other = towardsAfter ? after : before;
    vec2 across = (horizontal ? vec2(0.0, pixel.y) : vec2(pixel.x, 0.0)) * (towardsAfter ? 1.0 : -1.0);

    vec2 along = horizontal ? vec2(pixel.x, 0.0) : vec2(0.0, pixel.y);
    float middle = 0.5 * (center + other);
    float tolerance = 0.25 * abs(other - center);
    float endA, endB;
    float stepsA = followEdge(vTexCoord + across * 0.5, along, middle, tolerance, endA);
    float stepsB = followEdge(vTexCoord + across * 0.5, -along, middle, tolerance, endB);
    float end = stepsA < stepsB ? endA : endB;
    // The edge turns away from this pixel at one end of the piece and towards it at the other; only
    // near the latter does the pixel need to change.
    float shift = (end < 0.0) != (center < middle) ? 0.5 - min(stepsA, stepsB) / (stepsA + stepsB) : 0.0;

    // Thin lines and single pixels have no edge to follow. They stand out from the average around them.
    float average = (2.0 * (up + down + right + left) + upRight + upLeft + downRight + downLeft) / 12.0;
    float standsOut = smoothstep(0.0, 1.0, abs(average - center) / contrast);
    shift = max(shift, standsOut * standsOut * 0.5);
    return textureLod(uImage, vTexCoord + across * shift, 0.0).rgb;
}

void main() {
    vec3 color = texture(uImage, vTexCoord).rgb;
    if (uAntiAliasing) {
        color = antiAliased(color);
    }
    color += (random(gl_FragCoord.xy + float(uFrame % 100) * 31.0) - 0.5) * uGrain;
    // Noise of one 8 bit step turns the visible bands of a smooth gradient into invisible dots.
    fragColor = vec4(color + (evenNoise(gl_FragCoord.xy) - 0.5) / 255.0, 1.0);
}
