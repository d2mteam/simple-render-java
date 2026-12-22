#version 330 core
// Bloom, first half: shrinks an image to half its size. It uses 13 samples in five overlapping
// squares, because a plain 2x2 average would let small lights flicker when they move (Jimenez, "Next
// Generation Post Processing in Call of Duty: Advanced Warfare").
in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;
uniform bool uFirst; // the first step also keeps only what is bright
uniform float uExposure;
uniform float uThreshold;

float brightness(vec3 color) {
    return max(color.r, max(color.g, color.b));
}

/** Position in pixels relative to the middle. */
vec3 at(float x, float y) {
    vec3 color = texture(uImage, vTexCoord + vec2(x, y) / vec2(textureSize(uImage, 0))).rgb;
    return uFirst ? min(color * uExposure, 1000.0) : color; // the limit also removes infinity
}

void add(inout vec4 sum, vec3 a, vec3 b, vec3 c, vec3 d, float weight) {
    vec3 color = (a + b + c + d) * 0.25;
    if (uFirst) {
        weight /= 1.0 + brightness(color); // a single very bright pixel must not outshine all others
    }
    sum += vec4(color, 1.0) * weight;
}

/** Fades in smoothly around the threshold. */
vec3 brightPart(vec3 color) {
    float bright = brightness(color);
    float knee = uThreshold * 0.5 + 1e-4;
    float soft = clamp(bright - uThreshold + knee, 0.0, 2.0 * knee);
    return color * max(soft * soft / (4.0 * knee), bright - uThreshold) / max(bright, 1e-4);
}

void main() {
    vec3 a = at(-2.0, 2.0), b = at(0.0, 2.0), c = at(2.0, 2.0);
    vec3 d = at(-2.0, 0.0), e = at(0.0, 0.0), f = at(2.0, 0.0);
    vec3 g = at(-2.0, -2.0), h = at(0.0, -2.0), i = at(2.0, -2.0);
    vec4 sum = vec4(0.0);
    add(sum, at(-1.0, 1.0), at(1.0, 1.0), at(-1.0, -1.0), at(1.0, -1.0), 0.5);
    add(sum, a, b, d, e, 0.125);
    add(sum, b, c, e, f, 0.125);
    add(sum, d, e, g, h, 0.125);
    add(sum, e, f, h, i, 0.125);
    vec3 color = sum.rgb / sum.a;
    fragColor = vec4(uFirst ? brightPart(color) : color, 1.0);
}
