package com.simplerender.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class Matrix4fTest {
    private static final float EPSILON = 1e-5f;

    @Test
    void multiplyingByIdentityChangesNothing() {
        float[] m = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16 };
        assertArrayEquals(m, Matrix4f.multiply(Matrix4f.identity(), m), EPSILON);
        assertArrayEquals(m, Matrix4f.multiply(m, Matrix4f.identity()), EPSILON);
    }

    @Test
    void lookAtMovesEyeToOriginLookingDownMinusZ() {
        float[] view = Matrix4f.lookAt(new Vector3f(1, 2, 3), new Vector3f(1, 2, 0), new Vector3f(0, 1, 0));
        assertClose(0, 0, 0, Matrix4f.transformPoint(view, new Vector3f(1, 2, 3)));
        assertClose(0, 0, -3, Matrix4f.transformPoint(view, new Vector3f(1, 2, 0)));
    }

    @Test
    void composeScalesThenRotatesAroundXyzThenMoves() {
        float[] m = Matrix4f.compose(new Vector3f(10, 0, 0), new Vector3f(90, 0, 0), new Vector3f(1, 2, 1));
        assertClose(10, 0, 2, Matrix4f.transformPoint(m, new Vector3f(0, 1, 0))); // +Y turns to +Z

        // X first, then Z: +Y goes to +Z and stays there.
        m = Matrix4f.compose(Vector3f.ZERO, new Vector3f(90, 0, 90), Vector3f.ONE);
        assertClose(0, 0, 1, Matrix4f.transformPoint(m, new Vector3f(0, 1, 0)));

        // X first, then Y: +Y goes to +Z, then to +X.
        m = Matrix4f.compose(Vector3f.ZERO, new Vector3f(90, 90, 0), Vector3f.ONE);
        assertClose(1, 0, 0, Matrix4f.transformPoint(m, new Vector3f(0, 1, 0)));
    }

    @Test
    void invertUndoesTheMatrix() {
        float[] model = Matrix4f.compose(new Vector3f(1, -2, 3), new Vector3f(20, 50, -70), new Vector3f(1, 2, 0.5f));
        assertArrayEquals(Matrix4f.identity(), Matrix4f.multiply(Matrix4f.invert(model), model), EPSILON);

        float[] projection = Matrix4f.perspective(1.0f, 1.5f, 0.1f, 100.0f);
        Vector3f p = new Vector3f(0.4f, -0.3f, -5);
        Vector3f clip = Matrix4f.transformPoint(projection, p);
        Vector3f back = Matrix4f.transformPoint(Matrix4f.invert(projection), clip);
        assertEquals(0.0f, back.subtract(p).length(), 1e-2f);

        assertThrows(ArithmeticException.class, () -> Matrix4f.invert(new float[16]));
    }

    private static void assertClose(float x, float y, float z, Vector3f actual) {
        assertEquals(0.0f, actual.subtract(new Vector3f(x, y, z)).length(), EPSILON, "was " + actual);
    }
}
