package com.simplerender.asset;

/**
 * Moves, tiles and rotates a texture on the surface: {@code uv' = offset + rotate(tiling * uv)}.
 * Same meaning as glTF's {@code KHR_texture_transform}.
 *
 * @param tilingU         how many times the image repeats across the 0..1 UV range
 * @param rotationDegrees counter-clockwise rotation of the UVs around the UV origin (the top left corner of
 *                        the image), which makes the image itself turn clockwise on the surface
 */
public record UvTransform(float offsetU, float offsetV, float tilingU, float tilingV, float rotationDegrees) {
    public static final UvTransform IDENTITY = new UvTransform(0.0f, 0.0f, 1.0f, 1.0f, 0.0f);

    /** The first two rows of the 3x3 matrix, so {@code u' = dot(row0, (u, v, 1))}: {row0, row1}. */
    public float[] rows() {
        float cos = (float) Math.cos(Math.toRadians(rotationDegrees));
        float sin = (float) Math.sin(Math.toRadians(rotationDegrees));
        return new float[] {
                cos * tilingU, sin * tilingV, offsetU,
                -sin * tilingU, cos * tilingV, offsetV,
        };
    }
}
