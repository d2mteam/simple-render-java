#version 330 core
// Places a band, a few pixels wide, along an edge of the edited mesh, or a square on one of its vertices.
layout(location = 0) in vec4 aFrom; // place in the space of the mesh; 1 if this end is highlighted, or 0
layout(location = 1) in vec4 aTo;   // not used for a vertex

const float RIM = 2.0; // pixels around the line for its dark outline and smooth edges

uniform mat4 uModelView;
uniform mat4 uProjection;
uniform vec2 uImageSize; // in pixels
uniform bool uIsPoint;
uniform float uWidth;      // in pixels
uniform float uEdgeLength; // of the mesh on average, in the world

out vec2 vPosition;     // in pixels: how far along the line, and how far to its side
flat out vec2 vStart;   // the pixel where the line starts
flat out vec2 vAlong;   // its direction
flat out float vLength; // in pixels
flat out float vWidth;  // in pixels
// At both ends of the line. On the way from one to the other, they change evenly from pixel to pixel.
flat out vec2 vInverseDistance; // 1 / distance from the camera, straight ahead
flat out vec2 vHighlight;

vec2 pixel(vec3 position) {
    vec2 onScreen = position.xy * vec2(uProjection[0][0], uProjection[1][1]) / -position.z;
    return (onScreen * 0.5 + 0.5) * uImageSize;
}

void main() {
    vec4 to = uIsPoint ? aFrom : aTo;
    vec3 start = (uModelView * vec4(aFrom.xyz, 1.0)).xyz;
    vec3 end = (uModelView * vec4(to.xyz, 1.0)).xyz;
    vec2 highlight = vec2(aFrom.w, to.w);

    float near = uProjection[3][2] / (uProjection[2][2] - 1.0);
    if (start.z > -near && end.z > -near) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // behind the camera: nowhere in the image
        return;
    }
    // Only the part in front of the camera has a place on the screen.
    if (start.z > -near) {
        float cut = (-near - start.z) / (end.z - start.z);
        start = mix(start, end, cut);
        highlight.x = mix(highlight.x, highlight.y, cut);
    } else if (end.z > -near) {
        float cut = (-near - end.z) / (start.z - end.z);
        end = mix(end, start, cut);
        highlight.y = mix(highlight.y, highlight.x, cut);
    }

    vStart = pixel(start);
    vec2 line = pixel(end) - vStart;
    vLength = length(line);
    vAlong = vLength > 0.001 ? line / vLength : vec2(1.0, 0.0);
    vec2 side = vec2(-vAlong.y, vAlong.x);

    vWidth = uWidth;
    if (uIsPoint) {
        // Large points on a dense mesh would hide it. What is selected stays easier to see.
        float edgePixels = uEdgeLength * uProjection[1][1] * uImageSize.y * 0.5 / -start.z;
        vWidth = clamp(edgePixels * 0.3, highlight.x > 0.5 ? 4.0 : 1.5, uWidth);
    }
    bool atEnd = (gl_VertexID & 1) == 1;
    float radius = vWidth * 0.5 + RIM;
    vPosition = vec2(atEnd ? vLength + radius : -radius, (gl_VertexID & 2) == 2 ? radius : -radius);
    vInverseDistance = -1.0 / vec2(start.z, end.z);
    vHighlight = highlight;
    vec2 corner = vStart + vAlong * vPosition.x + side * vPosition.y;
    gl_Position = vec4(corner / uImageSize * 2.0 - 1.0, 0.0, 1.0);
}
