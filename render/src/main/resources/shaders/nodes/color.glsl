// Colour maths: HSV and the blending modes of the Mix Color node.

vec3 nodeRgbToHsv(vec3 c) {
    vec4 k = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    vec4 p = mix(vec4(c.bg, k.wz), vec4(c.gb, k.xy), step(c.b, c.g));
    vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
    float d = q.x - min(q.w, q.y);
    return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + 1e-10)), d / (q.x + 1e-10), q.x);
}

vec3 nodeHsvToRgb(vec3 c) {
    vec3 p = abs(fract(c.xxx + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
    return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}

/** mode: the position of the blending mode in the node's list of options. */
vec3 nodeBlend(int mode, vec3 a, vec3 b) {
    if (mode == 1) {
        return min(a, b);
    }
    if (mode == 2) {
        return a * b;
    }
    if (mode == 3) {
        return mix(vec3(0.0), 1.0 - (1.0 - a) / max(b, 1e-6), step(1e-6, b));
    }
    if (mode == 4) {
        return max(a, b);
    }
    if (mode == 5) {
        return 1.0 - (1.0 - a) * (1.0 - b);
    }
    if (mode == 6) {
        return mix(vec3(1.0), min(a / max(1.0 - b, 1e-6), 1.0), step(b, vec3(0.999999)));
    }
    if (mode == 7) {
        return a + b;
    }
    if (mode == 8) {
        return mix(2.0 * a * b, 1.0 - 2.0 * (1.0 - a) * (1.0 - b), step(0.5, a));
    }
    if (mode == 9) {
        return (1.0 - a) * b * a + a * (1.0 - (1.0 - b) * (1.0 - a));
    }
    if (mode == 10) {
        return a + 2.0 * b - 1.0;
    }
    if (mode == 11) {
        return abs(a - b);
    }
    if (mode == 12) {
        return a - b;
    }
    if (mode == 13) {
        return mix(a, a / max(b, 1e-6), step(1e-6, b));
    }
    return b;
}
