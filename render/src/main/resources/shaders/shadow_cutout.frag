#version 330 core
// Depth-only pass for alpha-masked casters: the parts that are cut out cast no shadow.
#include "material.glsl"

void main() {
    discardCutout();
}
