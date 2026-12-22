#version 330 core
// Shows the surface normals as colours, including the effect of the normal map.
#include "material.glsl"

out vec4 fragColor;

void main() {
    Surface s = readSurface();
    fragColor = vec4(s.normal * 0.5 + 0.5, s.opacity);
}
