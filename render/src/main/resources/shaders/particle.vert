#version 330 core
// Places the four corners of a particle so that it faces the camera.
layout(location = 0) in vec4 aPositionSize; // world position, diameter
layout(location = 1) in vec4 aColor;
layout(location = 2) in vec4 aVelocityAge;
layout(location = 3) in float aSeed;

const int STREAK = 2; // EmitterSettings.Look
const float STREAK_SECONDS = 0.035; // a streak is as long as the way flown in this time

uniform mat4 uView;
uniform mat4 uProjection;
uniform int uLook;
uniform float uPixelSize; // of a pixel at distance 1, in world units

out vec2 vCorner; // -1 to 1; for a streak, y runs from its tail to its head
out float vDistance; // from the camera
flat out vec4 vColor;
flat out float vRadius;
flat out float vAge;
flat out float vSeed;

void main() {
    vCorner = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
    vec3 position = (uView * vec4(aPositionSize.xyz, 1.0)).xyz;

    // Particles smaller than a pixel would flicker. They are drawn larger, but fainter instead.
    float radius = aPositionSize.w * 0.5;
    vRadius = max(radius, -position.z * uPixelSize * 0.75);
    float covered = radius / vRadius;
    vColor = vec4(aColor.rgb, aColor.a * (uLook == STREAK ? covered : covered * covered));
    vAge = aVelocityAge.w;
    vSeed = aSeed;

    if (uLook == STREAK) {
        // A band along the direction of flight, turned around it as far as possible to the camera.
        vec3 trail = mat3(uView) * aVelocityAge.xyz * STREAK_SECONDS;
        vec3 side = cross(trail, position);
        side = dot(side, side) > 1e-12 ? normalize(side) : vec3(1.0, 0.0, 0.0);
        vec3 ahead = normalize(cross(position, side));
        position += (side * vCorner.x + ahead * vCorner.y) * vRadius;
        position -= trail * (0.5 - 0.5 * vCorner.y);
    } else {
        position.xy += vCorner * vRadius;
    }
    vDistance = -position.z;
    gl_Position = uProjection * vec4(position, 1.0);
}
