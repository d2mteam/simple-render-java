#version 330 core
// Draws an edge or a vertex of the edited mesh, unless it is hidden behind a surface.
#include "scene_depth.glsl"

const vec3 PLAIN = vec3(0.82, 0.86, 0.92);
const vec3 HIGHLIGHTED = vec3(1.0, 0.6, 0.12);
const float OUTLINE = 0.45; // how dark

uniform vec2 uImageSize;
uniform bool uIsPoint;
uniform bool uSeeThrough; // draws what is hidden as well

in vec2 vPosition;
flat in vec2 vStart;
flat in vec2 vAlong;
flat in float vLength;
flat in float vWidth;
flat in vec2 vInverseDistance;
flat in vec2 vHighlight;

out vec4 fragColor;

float sceneAt(vec2 position) {
    return sceneDistance(ivec2(clamp(position, vec2(0.0), uImageSize - 1.0)));
}

/**
 * The farthest surface right next to the line. The line is itself on the edge of a surface: the pixel under it or
 * beside it shows that surface, or something behind it. Only if all of them are closer is the line hidden.
 */
float farthestSurface(vec2 center) {
    float farthest = sceneAt(center);
    if (uIsPoint) {
        for (int i = 0; i < 8; i++) {
            float angle = float(i) * 0.785398;
            farthest = max(farthest, sceneAt(center + vec2(cos(angle), sin(angle)) * 1.4));
        }
        return farthest;
    }
    vec2 side = vec2(-vAlong.y, vAlong.x);
    return max(farthest, max(sceneAt(center + side), sceneAt(center - side)));
}

void main() {
    float along = clamp(vPosition.x, 0.0, vLength);
    float way = vLength > 0.001 ? along / vLength : 0.0;
    float distance = 1.0 / mix(vInverseDistance.x, vInverseDistance.y, way);
    if (!uSeeThrough && distance > farthestSurface(vStart + vAlong * along) * 1.005) {
        discard;
    }
    float away = length(vec2(vPosition.x - along, vPosition.y)) - vWidth * 0.5; // from the border of the line
    float line = clamp(0.5 - away, 0.0, 1.0);
    float covered = max(line, clamp(1.5 - away, 0.0, 1.0) * OUTLINE);
    if (covered <= 0.0) {
        discard;
    }
    float highlight = mix(vHighlight.x, vHighlight.y, way);
    // Many short lines close together would cover the whole surface; they fade instead.
    float strength = uIsPoint ? 1.0 : mix(clamp(vLength / 25.0, 0.2, 1.0), 1.0, highlight);
    fragColor = vec4(mix(PLAIN, HIGHLIGHTED, highlight) * line, covered) * strength;
}
