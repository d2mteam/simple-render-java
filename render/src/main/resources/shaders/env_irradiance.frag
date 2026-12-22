#version 330 core
// Cosine-weighted average of the environment around each direction: the light a diffuse surface
// facing that way receives, divided by pi. A smooth, blurry source keeps this small loop enough.
#include "cubemap.glsl"

uniform samplerCube uSource; // on texture unit 1

const float PI = 3.14159265;
const int RINGS = 16;
const int STEPS = 48;
const float SOURCE_LOD = 3.5;

out vec4 fragColor;

void main() {
    vec3 normal = faceDirection();
    vec3 helper = abs(normal.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 right = normalize(cross(helper, normal));
    vec3 up = cross(normal, right);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < RINGS; i++) {
        float theta = (float(i) + 0.5) / float(RINGS) * 0.5 * PI;
        for (int j = 0; j < STEPS; j++) {
            float phi = (float(j) + 0.5) / float(STEPS) * 2.0 * PI;
            vec3 dir = normal * cos(theta) + sin(theta) * (cos(phi) * right + sin(phi) * up);
            sum += textureLod(uSource, dir, SOURCE_LOD).rgb * cos(theta) * sin(theta);
        }
    }
    fragColor = vec4(sum * PI / float(RINGS * STEPS), 1.0);
}
