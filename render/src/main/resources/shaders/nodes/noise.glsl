// Gradient noise in 3D, the fractal sum of it, and the Noise Texture node.

vec3 nodeHash3(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.xxy + p.yxx) * p.zyx);
}

float nodeCorner(vec3 cell, vec3 f, vec3 corner) {
    return dot(nodeHash3(cell + corner) * 2.0 - 1.0, f - corner);
}

/** Perlin-style noise from -1 to 1; 0 at every whole-numbered position. */
float nodePerlin(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = p - cell;
    vec3 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return 1.5 * mix(
            mix(mix(nodeCorner(cell, f, vec3(0, 0, 0)), nodeCorner(cell, f, vec3(1, 0, 0)), u.x),
                    mix(nodeCorner(cell, f, vec3(0, 1, 0)), nodeCorner(cell, f, vec3(1, 1, 0)), u.x), u.y),
            mix(mix(nodeCorner(cell, f, vec3(0, 0, 1)), nodeCorner(cell, f, vec3(1, 0, 1)), u.x),
                    mix(nodeCorner(cell, f, vec3(0, 1, 1)), nodeCorner(cell, f, vec3(1, 1, 1)), u.x), u.y), u.z);
}

/** Octaves of noise, each weaker by roughness; a fraction of detail blends in the last one. About -1 to 1. */
float nodeFbm(vec3 p, float detail, float roughness) {
    float sum = 0.0;
    float total = 0.0;
    float amplitude = 1.0;
    for (int i = 0; i < 16; i++) {
        float weight = clamp(detail - float(i) + 1.0, 0.0, 1.0);
        if (weight <= 0.0) {
            break;
        }
        sum += weight * amplitude * nodePerlin(p);
        total += weight * amplitude;
        amplitude *= roughness;
        p *= 2.0;
    }
    return sum / total;
}

/** Fac is the x of the result, Color all three. Each is around 0.5 within 0..1. */
vec3 nodeNoiseTexture(vec3 v, float scale, float detail, float roughness, float distortion) {
    vec3 p = v * scale;
    if (distortion != 0.0) {
        p += distortion * vec3(nodePerlin(p + vec3(7.3, 0.0, 0.0)), nodePerlin(p + vec3(0.0, 13.1, 0.0)),
                nodePerlin(p + vec3(0.0, 0.0, 29.7)));
    }
    vec3 n = vec3(nodeFbm(p, detail, roughness), nodeFbm(p + vec3(17.3, 31.7, 7.1), detail, roughness),
            nodeFbm(p + vec3(53.1, 11.9, 29.3), detail, roughness));
    return clamp(0.5 + 0.5 * n, 0.0, 1.0);
}
