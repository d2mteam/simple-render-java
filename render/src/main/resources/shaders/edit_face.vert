#version 330 core
// Places a triangle of a selected face. It is drawn as a quad with two corners in the same place.
layout(location = 0) in vec3 aCorners; // the numbers of its vertices

uniform samplerBuffer uVertices; // where they are, in the space of the mesh
uniform mat4 uModelView;
uniform mat4 uProjection;

out float vDistance; // from the camera, straight ahead

void main() {
    vec3 corner = texelFetch(uVertices, int(aCorners[min(gl_VertexID, 2)])).xyz;
    vec4 position = uModelView * vec4(corner, 1.0);
    vDistance = -position.z;
    gl_Position = uProjection * position;
}
