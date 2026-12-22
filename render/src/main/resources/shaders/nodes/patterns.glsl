// The Brick, Checker, Gradient and Wave texture nodes.
#include "nodes/noise.glsl"

/** x: the blend between the two brick colours, y: 1 on mortar. */
vec2 nodeBrick(vec3 v, float scale, float mortarSize, float bias, float width, float height, float offset) {
    vec3 p = v * scale;
    float row = floor(p.y / height);
    float shifted = p.x + (mod(row, 2.0) == 1.0 ? offset * width : 0.0);
    float brick = floor(shifted / width);
    vec2 inBrick = vec2(shifted - brick * width, p.y - row * height);
    float tint = clamp(nodeHash3(vec3(brick, row, 3.7)).x + bias, 0.0, 1.0);
    float edge = min(min(inBrick.x, inBrick.y), min(width - inBrick.x, height - inBrick.y));
    return vec2(tint, edge < mortarSize ? 1.0 : 0.0);
}

/** 1 on the cubes of Color1. */
float nodeChecker(vec3 v, float scale) {
    vec3 cell = floor(v * scale);
    return mod(cell.x + cell.y + cell.z, 2.0) == 0.0 ? 0.0 : 1.0;
}

/** type: the position of the gradient type in the node's list of options. */
float nodeGradient(int type, vec3 v) {
    float f = v.x;
    if (type == 1) {
        f = v.x * v.x;
    } else if (type == 2) {
        float x = clamp(v.x, 0.0, 1.0);
        f = x * x * (3.0 - 2.0 * x);
    } else if (type == 3) {
        f = (v.x + v.y) * 0.5;
    } else if (type == 4) {
        f = 1.0 - length(v);
    } else if (type == 5) {
        f = atan(v.y, v.x) / 6.2831853 + 0.5;
    }
    return clamp(f, 0.0, 1.0);
}

/** rings: 0 = bands along x, 1 = rings around z. profile: 0 = Sine, 1 = Saw, 2 = Triangle. */
float nodeWave(vec3 v, float scale, float distortion, float detail, float detailScale, int rings, int profile) {
    vec3 p = v * scale;
    float n = (rings == 1 ? length(p) : p.x) * 20.0;
    if (distortion != 0.0) {
        n += distortion * nodeFbm(p * detailScale, detail, 0.5);
    }
    float t = n / 6.2831853;
    if (profile == 1) {
        return t - floor(t);
    }
    if (profile == 2) {
        return abs(2.0 * (t - floor(t + 0.5)));
    }
    return 0.5 + 0.5 * sin(n - 1.5707963);
}
