package com.simplerender.trace.nodes;

/** {@code shaders/nodes/voronoi.glsl}: cells around random points, searched in the 27 cells around a position. */
final class Voronoi {
    private Voronoi() {
    }

    /**
     * @param feature 0 = F1, 1 = F2, 2 = distance to the nearest cell edge
     * @param vector  the register of the position before {@code scale}; the last three are the registers to write
     */
    static void cell(Registers r, int vector, float scale, float randomness, int feature, int distance, int color,
            int position) {
        float px = r.get(vector) * scale;
        float py = r.get(vector + 1) * scale;
        float pz = r.get(vector + 2) * scale;
        float cellX = (float) Math.floor(px);
        float cellY = (float) Math.floor(py);
        float cellZ = (float) Math.floor(pz);
        float d1 = 8.0f;
        float d2 = 8.0f;
        float nearestCellX = cellX;
        float nearestCellY = cellY;
        float nearestCellZ = cellZ;
        float nearestX = px;
        float nearestY = py;
        float nearestZ = pz;
        float[] hash = new float[3];
        for (int z = -1; z <= 1; z++) {
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    float cx = cellX + x;
                    float cy = cellY + y;
                    float cz = cellZ + z;
                    Noise.hash(cx, cy, cz, hash);
                    float pointX = cx + 0.5f + (hash[0] - 0.5f) * randomness;
                    float pointY = cy + 0.5f + (hash[1] - 0.5f) * randomness;
                    float pointZ = cz + 0.5f + (hash[2] - 0.5f) * randomness;
                    float d = length(pointX - px, pointY - py, pointZ - pz);
                    if (d < d1) {
                        d2 = d1;
                        d1 = d;
                        nearestCellX = cx;
                        nearestCellY = cy;
                        nearestCellZ = cz;
                        nearestX = pointX;
                        nearestY = pointY;
                        nearestZ = pointZ;
                    } else if (d < d2) {
                        d2 = d;
                    }
                }
            }
        }
        Noise.hash(nearestCellX + 11.7f, nearestCellY + 11.7f, nearestCellZ + 11.7f, hash);
        r.set(color, hash[0], hash[1], hash[2]);
        float size = Math.max(scale, 1e-6f);
        r.set(position, nearestX / size, nearestY / size, nearestZ / size);
        r.set(distance, feature == 1 ? d2 : d1);
        if (feature != 2) {
            return;
        }
        float edge = 8.0f;
        for (int z = -1; z <= 1; z++) {
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    float cx = nearestCellX + x;
                    float cy = nearestCellY + y;
                    float cz = nearestCellZ + z;
                    Noise.hash(cx, cy, cz, hash);
                    float pointX = cx + 0.5f + (hash[0] - 0.5f) * randomness;
                    float pointY = cy + 0.5f + (hash[1] - 0.5f) * randomness;
                    float pointZ = cz + 0.5f + (hash[2] - 0.5f) * randomness;
                    float dx = pointX - nearestX;
                    float dy = pointY - nearestY;
                    float dz = pointZ - nearestZ;
                    float squared = dx * dx + dy * dy + dz * dz;
                    if (squared > 1e-6f) {
                        float apart = (float) Math.sqrt(squared);
                        edge = Math.min(edge, (0.5f * (pointX + nearestX) - px) * (dx / apart)
                                + (0.5f * (pointY + nearestY) - py) * (dy / apart)
                                + (0.5f * (pointZ + nearestZ) - pz) * (dz / apart));
                    }
                }
            }
        }
        r.set(distance, edge);
    }

    private static float length(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
