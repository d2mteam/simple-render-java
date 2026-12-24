package com.simplerender.importer.gltf;

import com.simplerender.math.Matrix4f;

/**
 * A matrix that turns something before it stretches it, so that right angles do not stay right. glTF allows no node
 * with such a matrix, but it is the same as two nodes that are allowed: {@code matrix = outer × inner}.
 *
 * @param outer turns, stretches and moves
 * @param inner only turns; the identity if {@code matrix} was not slanted
 */
record Slant(float[] outer, float[] inner) {
    static Slant of(float[] matrix) {
        double[][] columns = new double[3][6]; // those of the outer matrix, then those of the turn that leads to them
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                columns[column][row] = matrix[column * 4 + row];
            }
            columns[column][3 + column] = 1;
        }
        for (int round = 0; round < 10; round++) { // each comes much closer than the one before
            makePerpendicular(columns[0], columns[1]);
            makePerpendicular(columns[0], columns[2]);
            makePerpendicular(columns[1], columns[2]);
        }
        float[] outer = matrix.clone();
        float[] inner = Matrix4f.identity();
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                outer[column * 4 + row] = (float) columns[column][row];
                inner[row * 4 + column] = (float) columns[column][3 + row]; // the turn back
            }
        }
        return new Slant(outer, inner);
    }

    /** Turns two columns in the plane between them until their first three numbers are at a right angle. */
    private static void makePerpendicular(double[] a, double[] b) {
        double aa = a[0] * a[0] + a[1] * a[1] + a[2] * a[2];
        double bb = b[0] * b[0] + b[1] * b[1] + b[2] * b[2];
        double ab = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        if (ab * ab <= 1e-14 * aa * bb) {
            return;
        }
        double half = (bb - aa) / (2 * ab);
        double tan = Math.copySign(1, half) / (Math.abs(half) + Math.sqrt(1 + half * half));
        double cos = 1 / Math.sqrt(1 + tan * tan);
        for (int i = 0; i < 6; i++) {
            double before = a[i];
            a[i] = cos * (before - tan * b[i]);
            b[i] = cos * (tan * before + b[i]);
        }
    }
}
