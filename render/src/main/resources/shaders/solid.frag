#version 330 core
// A plain grey surface under lamps that move with the camera: shows the shape and nothing of the material.
#include "surface.glsl"

const vec3 GREY = vec3(0.42);
const vec3 KEY = normalize(vec3(-0.5, 0.9, 0.55)); // towards the lamps, seen from the camera: right, up, back
const vec3 FILL = normalize(vec3(0.9, 0.1, 0.35));
const vec3 RIM = normalize(vec3(0.1, -0.7, -0.5));

uniform mat4 uView;

out vec4 fragColor;

/** Light from a large lamp, which reaches a little around the corner. */
float lit(vec3 normal, vec3 lamp) {
    return max(dot(normal, lamp) * 0.85 + 0.15, 0.0);
}

void main() {
    vec3 normal = normalize(vNormal);
    vec3 towardsViewer = cross(dFdx(vWorldPosition), dFdy(vWorldPosition)); // see readSurface() in material.glsl
    normal = mat3(uView) * (dot(normal, towardsViewer) < 0.0 ? -normal : normal);

    float light = 0.12 + 0.95 * lit(normal, KEY) + 0.25 * lit(normal, FILL) + 0.12 * lit(normal, RIM);
    float shine = pow(max(dot(normal, normalize(KEY + vec3(0.0, 0.0, 1.0))), 0.0), 40.0) * 0.12;
    fragColor = vec4(GREY * light + shine, 1.0);
}
