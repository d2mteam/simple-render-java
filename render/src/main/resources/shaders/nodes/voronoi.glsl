// The Voronoi Texture node: cells around random points, searched in the 27 cells around a position.
#include "nodes/noise.glsl"

struct NodeVoronoi {
    float distance;
    vec3 color;
    vec3 position;
};

vec3 nodeVoronoiPoint(vec3 cell, float randomness) {
    return cell + 0.5 + (nodeHash3(cell) - 0.5) * randomness;
}

/** feature: 0 = F1, 1 = F2, 2 = distance to the nearest cell edge. */
NodeVoronoi nodeVoronoi(vec3 v, float scale, float randomness, int feature) {
    vec3 p = v * scale;
    vec3 cell = floor(p);
    float d1 = 8.0;
    float d2 = 8.0;
    vec3 nearestCell = cell;
    vec3 nearestPoint = p;
    for (int z = -1; z <= 1; z++) {
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                vec3 c = cell + vec3(x, y, z);
                vec3 point = nodeVoronoiPoint(c, randomness);
                float d = distance(point, p);
                if (d < d1) {
                    d2 = d1;
                    d1 = d;
                    nearestCell = c;
                    nearestPoint = point;
                } else if (d < d2) {
                    d2 = d;
                }
            }
        }
    }
    NodeVoronoi result;
    result.color = nodeHash3(nearestCell + 11.7);
    result.position = nearestPoint / max(scale, 1e-6);
    result.distance = feature == 1 ? d2 : d1;
    if (feature == 2) {
        float edge = 8.0;
        for (int z = -1; z <= 1; z++) {
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    vec3 point = nodeVoronoiPoint(nearestCell + vec3(x, y, z), randomness);
                    if (dot(point - nearestPoint, point - nearestPoint) > 1e-6) {
                        edge = min(edge, dot(0.5 * (point + nearestPoint) - p, normalize(point - nearestPoint)));
                    }
                }
            }
        }
        result.distance = edge;
    }
    return result;
}
