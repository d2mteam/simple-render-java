package com.simplerender.math;

/**
 * Static helpers for 4x4 matrices stored as {@code float[16]} in column-major order (the
 * OpenGL convention: elements 12, 13, 14 are the translation).
 */
public final class Matrix4f {
    private Matrix4f() {
    }

    public static float[] identity() {
        float[] m = new float[16];
        m[0] = 1.0f;
        m[5] = 1.0f;
        m[10] = 1.0f;
        m[15] = 1.0f;
        return m;
    }

    /**
     * {@code translate * rotateZ * rotateY * rotateX * scale}: a point is scaled first, then
     * turned around X, Y and Z, then moved.
     */
    public static float[] compose(Vector3f position, Vector3f rotationDegrees, Vector3f scale) {
        double rx = Math.toRadians(rotationDegrees.x());
        double ry = Math.toRadians(rotationDegrees.y());
        double rz = Math.toRadians(rotationDegrees.z());
        float cx = (float) Math.cos(rx);
        float sx = (float) Math.sin(rx);
        float cy = (float) Math.cos(ry);
        float sy = (float) Math.sin(ry);
        float cz = (float) Math.cos(rz);
        float sz = (float) Math.sin(rz);

        float[] m = new float[16];
        m[0] = cz * cy * scale.x();
        m[1] = sz * cy * scale.x();
        m[2] = -sy * scale.x();
        m[4] = (cz * sy * sx - sz * cx) * scale.y();
        m[5] = (sz * sy * sx + cz * cx) * scale.y();
        m[6] = cy * sx * scale.y();
        m[8] = (cz * sy * cx + sz * sx) * scale.z();
        m[9] = (sz * sy * cx - cz * sx) * scale.z();
        m[10] = cy * cx * scale.z();
        m[12] = position.x();
        m[13] = position.y();
        m[14] = position.z();
        m[15] = 1.0f;
        return m;
    }

    /**
     * {@code translate * rotate * scale}, as glTF stores the place of a node.
     *
     * @param t translation
     * @param q rotation as a unit quaternion (x, y, z, w)
     * @param s scale
     */
    public static float[] fromQuaternion(float[] t, float[] q, float[] s) {
        float x2 = q[0] + q[0];
        float y2 = q[1] + q[1];
        float z2 = q[2] + q[2];
        float xx = q[0] * x2, xy = q[0] * y2, xz = q[0] * z2;
        float yy = q[1] * y2, yz = q[1] * z2, zz = q[2] * z2;
        float wx = q[3] * x2, wy = q[3] * y2, wz = q[3] * z2;
        return new float[] {
                (1 - (yy + zz)) * s[0], (xy + wz) * s[0], (xz - wy) * s[0], 0,
                (xy - wz) * s[1], (1 - (xx + zz)) * s[1], (yz + wx) * s[1], 0,
                (xz + wy) * s[2], (yz - wx) * s[2], (1 - (xx + yy)) * s[2], 0,
                t[0], t[1], t[2], 1,
        };
    }

    public static float[] perspective(float fovRadians, float aspect, float near, float far) {
        float[] m = new float[16];
        float f = 1.0f / (float) Math.tan(fovRadians / 2.0f);
        m[0] = f / aspect;
        m[5] = f;
        m[10] = (far + near) / (near - far);
        m[11] = -1.0f;
        m[14] = (2.0f * far * near) / (near - far);
        return m;
    }

    public static float[] orthographic(float left, float right, float bottom, float top, float near, float far) {
        float[] m = identity();
        m[0] = 2.0f / (right - left);
        m[5] = 2.0f / (top - bottom);
        m[10] = -2.0f / (far - near);
        m[12] = -(right + left) / (right - left);
        m[13] = -(top + bottom) / (top - bottom);
        m[14] = -(far + near) / (far - near);
        return m;
    }

    public static float[] lookAt(Vector3f eye, Vector3f center, Vector3f up) {
        Vector3f f = center.subtract(eye).normalize();
        Vector3f s = f.cross(up).normalize();
        Vector3f u = s.cross(f);

        float[] m = identity();
        m[0] = s.x();
        m[4] = s.y();
        m[8] = s.z();

        m[1] = u.x();
        m[5] = u.y();
        m[9] = u.z();

        m[2] = -f.x();
        m[6] = -f.y();
        m[10] = -f.z();

        m[12] = -s.dot(eye);
        m[13] = -u.dot(eye);
        m[14] = f.dot(eye);
        return m;
    }

    /** {@code left * right}: applies {@code right} first. */
    public static float[] multiply(float[] left, float[] right) {
        float[] result = new float[16];
        for (int col = 0; col < 4; col++) {
            int colOffset = col * 4;
            for (int row = 0; row < 4; row++) {
                result[colOffset + row] =
                        left[row] * right[colOffset]
                                + left[row + 4] * right[colOffset + 1]
                                + left[row + 8] * right[colOffset + 2]
                                + left[row + 12] * right[colOffset + 3];
            }
        }
        return result;
    }

    /** Transforms a point, including the perspective divide if {@code m} is a projection. */
    public static Vector3f transformPoint(float[] m, Vector3f p) {
        float w = m[3] * p.x() + m[7] * p.y() + m[11] * p.z() + m[15];
        float inverseW = w == 0.0f ? 1.0f : 1.0f / w;
        return new Vector3f(
                (m[0] * p.x() + m[4] * p.y() + m[8] * p.z() + m[12]) * inverseW,
                (m[1] * p.x() + m[5] * p.y() + m[9] * p.z() + m[13]) * inverseW,
                (m[2] * p.x() + m[6] * p.y() + m[10] * p.z() + m[14]) * inverseW);
    }

    /** Rotates and scales a direction; the translation is ignored. The result is not normalised. */
    public static Vector3f transformDirection(float[] m, Vector3f d) {
        return new Vector3f(
                m[0] * d.x() + m[4] * d.y() + m[8] * d.z(),
                m[1] * d.x() + m[5] * d.y() + m[9] * d.z(),
                m[2] * d.x() + m[6] * d.y() + m[10] * d.z());
    }

    /** Whether a transform turns shapes into their mirror image, so that the front of triangles becomes their back. */
    public static boolean isMirroring(float[] m) {
        return volumeScale(m) < 0;
    }

    /** How much longer a transform makes things; if that depends on their direction, the average. */
    public static float averageScale(float[] m) {
        return (float) Math.cbrt(Math.abs(volumeScale(m)));
    }

    /** The determinant without the translation. */
    private static float volumeScale(float[] m) {
        return m[0] * (m[5] * m[10] - m[6] * m[9])
                - m[4] * (m[1] * m[10] - m[2] * m[9])
                + m[8] * (m[1] * m[6] - m[2] * m[5]);
    }

    /**
     * General inverse.
     *
     * @throws ArithmeticException if the matrix has no inverse (for example a zero scale)
     */
    public static float[] invert(float[] m) {
        // Cofactors built from the 2x2 determinants of the first and last two columns.
        double a0 = (double) m[0] * m[5] - (double) m[1] * m[4];
        double a1 = (double) m[0] * m[6] - (double) m[2] * m[4];
        double a2 = (double) m[0] * m[7] - (double) m[3] * m[4];
        double a3 = (double) m[1] * m[6] - (double) m[2] * m[5];
        double a4 = (double) m[1] * m[7] - (double) m[3] * m[5];
        double a5 = (double) m[2] * m[7] - (double) m[3] * m[6];
        double b0 = (double) m[8] * m[13] - (double) m[9] * m[12];
        double b1 = (double) m[8] * m[14] - (double) m[10] * m[12];
        double b2 = (double) m[8] * m[15] - (double) m[11] * m[12];
        double b3 = (double) m[9] * m[14] - (double) m[10] * m[13];
        double b4 = (double) m[9] * m[15] - (double) m[11] * m[13];
        double b5 = (double) m[10] * m[15] - (double) m[11] * m[14];
        double determinant = a0 * b5 - a1 * b4 + a2 * b3 + a3 * b2 - a4 * b1 + a5 * b0;
        if (determinant == 0.0) {
            throw new ArithmeticException("Matrix has no inverse");
        }
        double d = 1.0 / determinant;
        return new float[] {
                (float) ((m[5] * b5 - m[6] * b4 + m[7] * b3) * d),
                (float) ((-m[1] * b5 + m[2] * b4 - m[3] * b3) * d),
                (float) ((m[13] * a5 - m[14] * a4 + m[15] * a3) * d),
                (float) ((-m[9] * a5 + m[10] * a4 - m[11] * a3) * d),
                (float) ((-m[4] * b5 + m[6] * b2 - m[7] * b1) * d),
                (float) ((m[0] * b5 - m[2] * b2 + m[3] * b1) * d),
                (float) ((-m[12] * a5 + m[14] * a2 - m[15] * a1) * d),
                (float) ((m[8] * a5 - m[10] * a2 + m[11] * a1) * d),
                (float) ((m[4] * b4 - m[5] * b2 + m[7] * b0) * d),
                (float) ((-m[0] * b4 + m[1] * b2 - m[3] * b0) * d),
                (float) ((m[12] * a4 - m[13] * a2 + m[15] * a0) * d),
                (float) ((-m[8] * a4 + m[9] * a2 - m[11] * a0) * d),
                (float) ((-m[4] * b3 + m[5] * b1 - m[6] * b0) * d),
                (float) ((m[0] * b3 - m[1] * b1 + m[2] * b0) * d),
                (float) ((-m[12] * a3 + m[13] * a1 - m[14] * a0) * d),
                (float) ((m[8] * a3 - m[9] * a1 + m[10] * a0) * d),
        };
    }
}
