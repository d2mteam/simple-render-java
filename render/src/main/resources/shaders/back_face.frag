#version 330 core
// The back of a transmissive solid, for the light that bends again where it leaves: see transmission.glsl.

in vec3 vWorldPosition;
in vec3 vNormal;

uniform vec3 uCameraPosition;

out vec4 fragColor; // outward normal and distance from the camera

void main() {
    fragColor = vec4(normalize(vNormal), distance(uCameraPosition, vWorldPosition));
}
