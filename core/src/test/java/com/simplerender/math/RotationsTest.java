package com.simplerender.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import org.junit.jupiter.api.Test;

class RotationsTest {
    private static final float EPSILON = 1e-3f;

    @Test
    void eulerAnglesRebuildTheSameRotationAndStayCloseToTheOldOnes() {
        Random random = new Random(1);
        for (int i = 0; i < 500; i++) {
            float[] m = Matrix4f.multiply(
                    Rotations.axisAngle(randomAxis(random), random.nextDouble(-400, 400)),
                    euler(random.nextFloat(-180, 180), random.nextFloat(-180, 180), random.nextFloat(-180, 180)));
            assertArrayEquals(m, compose(Rotations.toEulerDegrees(m, Vector3f.ZERO)), EPSILON);
        }
        // Looking straight along Z (gimbal lock) and turning on and on past 360 degrees.
        float[] locked = euler(40, 90, 25);
        assertArrayEquals(locked, compose(Rotations.toEulerDegrees(locked, new Vector3f(0, 90, 25))), EPSILON);
        assertClose(new Vector3f(0, 725, 0), Rotations.toEulerDegrees(euler(0, 5, 0), new Vector3f(0, 715, 0)));
    }

    private static Vector3f randomAxis(Random random) {
        return new Vector3f(random.nextFloat(-1, 1), random.nextFloat(-1, 1), random.nextFloat(-1, 1)).normalize();
    }

    private static float[] euler(float x, float y, float z) {
        return compose(new Vector3f(x, y, z));
    }

    private static float[] compose(Vector3f degrees) {
        return Matrix4f.compose(Vector3f.ZERO, degrees, Vector3f.ONE);
    }

    private static void assertClose(Vector3f expected, Vector3f actual) {
        assertEquals(0.0f, actual.subtract(expected).length(), 0.01f, "was " + actual);
    }
}
