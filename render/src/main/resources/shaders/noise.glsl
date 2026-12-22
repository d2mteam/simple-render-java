/** A random number from 0 to 1 for every whole-numbered position (Dave Hoskins, "Hash without Sine"). */
float random(vec2 p) {
    vec3 q = fract(p.xyx * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

/** Random numbers at whole-numbered positions with smooth transitions between them. */
float smoothNoise(vec2 p) {
    vec2 cell = floor(p);
    vec2 t = p - cell;
    t = t * t * (3.0 - 2.0 * t);
    return mix(mix(random(cell), random(cell + vec2(1.0, 0.0)), t.x),
            mix(random(cell + vec2(0.0, 1.0)), random(cell + vec2(1.0, 1.0)), t.x), t.y);
}

/**
 * Like random(), but the values of neighbouring pixels are spread out evenly, which makes the noise
 * hard to see (Jimenez, "Interleaved Gradient Noise").
 */
float evenNoise(vec2 pixel) {
    return fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
}
