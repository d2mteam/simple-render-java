#version 330 core
// One colour for all edges.

uniform vec4 uColor;

out vec4 fragColor;

void main() {
    fragColor = uColor;
}
