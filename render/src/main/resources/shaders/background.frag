#version 330 core
// Draws the environment behind the scene, with the sun.
#include "sky.glsl"

in vec2 vTexCoord;
uniform mat4 uInverseViewProjection;
uniform vec3 uCameraPosition;
uniform float uIntensity;

out vec4 fragColor;

void main() {
    vec4 world = uInverseViewProjection * vec4(vTexCoord * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = normalize(world.xyz / world.w - uCameraPosition);
    fragColor = vec4(environmentRadiance(dir, true) * uIntensity, 1.0);
}
