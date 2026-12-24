#version 330 core
// Places a band, a few pixels wide, along an edge of the edited mesh. Short edges become lines of one pixel, and
// vertices become points.
layout(location = 0) in vec4 aEnds; // the numbers of the vertices at both ends; 1 if they are highlighted, or 0

const float OUTLINE_WIDTH = 1.5; // pixels around a line or point
const float SHORT = 10.0;        // pixels; edges below this are many, and bands would take long and hide the mesh
const float DENSE = 5.0;         // pixels; where edges are shorter, only highlighted points are drawn

uniform samplerBuffer uVertices; // where they are, in the space of the mesh
uniform mat4 uModelView;
uniform mat4 uProjection;
uniform vec2 uImageSize; // in pixels
uniform bool uIsPoint;
uniform bool uIsThin;      // draws the short edges, and otherwise the others
uniform float uWidth;      // in pixels
uniform float uEdgeLength; // of the mesh on average, in the world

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
    vec3 start = (uModelView * vec4(texelFetch(uVertices, int(aEnds.x)).xyz, 1.0)).xyz;
    vec3 end = (uModelView * vec4(texelFetch(uVertices, int(aEnds.y)).xyz, 1.0)).xyz;
    vec2 highlight = aEnds.zw;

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
    vWidth = uWidth;
    vInverseDistance = -1.0 / vec2(start.z, end.z);
    vHighlight = highlight;
    if (!uIsPoint && uIsThin != (vLength < SHORT)) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    bool atEnd = (gl_VertexID & 1) == 1;
    vec2 corner = atEnd ? vStart + line : vStart;
    if (uIsPoint) {
        float edgePixels = uEdgeLength * uProjection[1][1] * uImageSize.y * 0.5 / -start.z;
        bool isHighlighted = highlight.x > 0.5;
        // Large points on a dense mesh would hide it. What is selected stays easier to see.
        vWidth = clamp(edgePixels * 0.3, isHighlighted ? 4.0 : 1.5, uWidth);
        gl_PointSize = vWidth + 2.0 * OUTLINE_WIDTH + 1.0; // one more, as some drivers round it
        if (!isHighlighted && edgePixels < DENSE) {
            corner = vec2(-100.0); // outside of the picture
        }
    } else if (!uIsThin) {
        float radius = vWidth * 0.5 + OUTLINE_WIDTH;
        vec2 side = vec2(-vAlong.y, vAlong.x);
        corner += vAlong * (atEnd ? radius : -radius) + side * ((gl_VertexID & 2) == 2 ? radius : -radius);
    }
    gl_Position = vec4(corner / uImageSize * 2.0 - 1.0, 0.0, 1.0);
}
