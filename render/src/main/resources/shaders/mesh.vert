#version 330 core
// Vertex shader for every pass that draws scene meshes with their material.
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv0;
layout(location = 3) in vec2 aUv1;
layout(location = 4) in vec3 aTangent;
layout(location = 5) in vec3 aBitangent;

uniform mat4 uViewProjection;
uniform mat4 uModel;

out vec3 vWorldPosition;
out vec3 vObjectPosition;
out vec3 vNormal;
out vec3 vTangent;
out vec3 vBitangent;
out vec2 vUv0;
out vec2 vUv1;

void main() {
    vec4 worldPosition = uModel * vec4(aPosition, 1.0);
    mat3 model = mat3(uModel);
    vWorldPosition = worldPosition.xyz;
    vObjectPosition = aPosition;
    vNormal = transpose(inverse(model)) * aNormal; // stays perpendicular under non-uniform scale
    vTangent = model * aTangent;
    vBitangent = model * aBitangent;
    vUv0 = aUv0;
    vUv1 = aUv1;
    gl_Position = uViewProjection * worldPosition;
}
