package com.simplerender.math;

/**
 * Converts between rotation matrices and Euler angles. Angles are in degrees and mean the same
 * as in {@link Matrix4f#compose}: around X first, then Y, then Z.
 */
public final class Rotations {
    /** Closer than this to looking straight along Z (cosine of the Y angle), X and Z turn around the same axis. */
    private static final double GIMBAL_LOCK = 1e-4;

    private Rotations() {
    }

    /** Matrix that turns around {@code axis} (a unit vector), counter-clockwise when the axis points at the viewer. */
    public static float[] axisAngle(Vector3f axis, double degrees) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        double t = 1.0 - cos;
        double x = axis.x();
        double y = axis.y();
        double z = axis.z();
        float[] m = Matrix4f.identity();
        m[0] = (float) (t * x * x + cos);
        m[1] = (float) (t * x * y + sin * z);
        m[2] = (float) (t * x * z - sin * y);
        m[4] = (float) (t * x * y - sin * z);
        m[5] = (float) (t * y * y + cos);
        m[6] = (float) (t * y * z + sin * x);
        m[8] = (float) (t * x * z + sin * y);
        m[9] = (float) (t * y * z - sin * x);
        m[10] = (float) (t * z * z + cos);
        return m;
    }

    /**
     * The Euler angles of a rotation matrix without scale.
     *
     * <p>Every rotation can be written with many different angles (0, 180, 0 is the same as
     * 180, 0, 180). This picks the ones closest to {@code near}, so the numbers an editor shows
     * change smoothly while an object is turned.
     */
    public static Vector3f toEulerDegrees(float[] m, Vector3f near) {
        double cosY = Math.hypot(m[0], m[1]);
        double y = Math.toDegrees(Math.atan2(-m[2], cosY));
        if (cosY < GIMBAL_LOCK) {
            // Only the sum or difference of X and Z matters here: keep Z, let X do the rest.
            double z = near.z();
            double x = y > 0
                    ? z + Math.toDegrees(Math.atan2(m[4], m[5]))
                    : -z + Math.toDegrees(Math.atan2(-m[4], m[5]));
            return closest(x, y, z, near);
        }
        double x = Math.toDegrees(Math.atan2(m[6], m[10]));
        double z = Math.toDegrees(Math.atan2(m[1], m[0]));
        Vector3f first = closest(x, y, z, near);
        Vector3f second = closest(x + 180.0, 180.0 - y, z + 180.0, near);
        return difference(first, near) <= difference(second, near) ? first : second;
    }

    /** Adds full turns to each angle until it is as close as possible to the one in {@code near}. */
    private static Vector3f closest(double x, double y, double z, Vector3f near) {
        return new Vector3f(closest(x, near.x()), closest(y, near.y()), closest(z, near.z()));
    }

    private static float closest(double angle, double near) {
        return (float) (angle + 360.0 * Math.rint((near - angle) / 360.0));
    }

    private static float difference(Vector3f a, Vector3f b) {
        return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z());
    }
}
