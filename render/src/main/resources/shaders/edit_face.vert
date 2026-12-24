#version 330 core
// Places a triangle of a selected face. It is drawn as a quad with two corners in the same place.
layout(location = 0) in vec3 aCorner0; // in the space of the mesh, like the others
layout(location = 1) in vec3 aCorner1;
layout(location = 2) in vec3 aCorner2;

uniform mat4 uModelView;
uniform mat4 uProjection;

out float vDistance; // from the camera, straight ahead

void main() {
    vec3 corner = gl_VertexID == 0 ? aCorner0 : gl_VertexID == 1 ? aCorner1 : aCorner2;
    vec4 position = uModelView * vec4(corner, 1.0);
    vDistance = -position.z;
    gl_Position = uProjection * position;
}
