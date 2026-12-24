package com.simplerender.animation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnimationTest {
    private static final float EPSILON = 1e-5f;

    @Test
    void interpolatesAndRepeats() {
        float[] times = { 1, 3 };
        Channel step = new Channel(0, Channel.Path.TRANSLATION, Channel.Interpolation.STEP, times,
                new float[] { 0, 0, 0, 4, 0, 0 });
        Channel linear = new Channel(0, Channel.Path.TRANSLATION, Channel.Interpolation.LINEAR, times,
                new float[] { 0, 0, 0, 4, 0, 0 });
        // Per key: tangent in, value, tangent out.
        Channel cubic = new Channel(0, Channel.Path.TRANSLATION, Channel.Interpolation.CUBICSPLINE, times,
                new float[] { 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 4, 0, 0, 0, 0, 0 });

        assertArrayEquals(new float[] { 0, 0, 0 }, step.sample(2.9f), EPSILON);
        assertArrayEquals(new float[] { 1, 0, 0 }, linear.sample(1.5f), EPSILON);
        assertArrayEquals(new float[] { 2.5f, 0, 0 }, cubic.sample(2), EPSILON); // 4 / 2 + 2 s * 2 / 8
        assertArrayEquals(new float[] { 0, 0, 0 }, cubic.sample(0), EPSILON); // before the first key
        assertArrayEquals(new float[] { 4, 0, 0 }, linear.sample(9), EPSILON); // after the last one

        // Half way to 90 degrees about Z, although the quaternion of the second key has the other sign.
        float h = (float) Math.sqrt(0.5);
        Channel turn = new Channel(0, Channel.Path.ROTATION, Channel.Interpolation.LINEAR, times,
                new float[] { 0, 0, 0, 1, 0, 0, -h, -h });
        assertArrayEquals(new float[] { 0, 0, 0.3826834f, 0.9238795f }, turn.sample(2), EPSILON);

        Clip clip = new Clip("c", List.of(linear));
        assertArrayEquals(linear.sample(2), linear.sample(clip.localTime(3 * 4 + 2)), EPSILON);
    }

    @Test
    void bendsABarAtItsJointAndMorphsIt() {
        // Two vertices on the X axis: the first on joint 0 at the origin, the second on joint 1 at x = 1.
        MeshData bar = new MeshData(new float[] { 0.5f, 0, 0, 2, 0, 0 }, new float[] { 0, 1, 0, 0, 1, 0 },
                null, new int[0]);
        float[] none = { 0, 0, 0 };
        float[] one = { 1, 1, 1 };
        float[] noTurn = { 0, 0, 0, 1 };
        float h = (float) Math.sqrt(0.5);
        Channel bend = new Channel(1, Channel.Path.ROTATION, Channel.Interpolation.LINEAR, new float[] { 0, 1 },
                new float[] { 0, 0, 0, 1, 0, 0, h, h });
        Rig rig = new Rig(List.of(
                new Rig.Node("root", -1, none, noTurn, one, null, new float[] { 0.5f }),
                new Rig.Node("elbow", 0, new float[] { 1, 0, 0 }, noTurn, one, null, new float[0])),
                List.of(new Clip("bend", List.of(bend, new Channel(0, Channel.Path.WEIGHTS,
                        Channel.Interpolation.STEP, new float[] { 2 }, new float[] { 0.5f })))));
        float[] toElbow = Matrix4f.identity();
        toElbow[12] = -1;
        Skin skin = new Skin(new int[] { 0, 1 }, new float[][] { Matrix4f.identity(), toElbow },
                new int[] { 0, 1 }, new float[] { 1, 1 });
        MorphTarget raise = new MorphTarget(new float[] { 0, 2, 0, 0, 0, 0 }, null, null);

        MeshData bent = Deformer.deform(bar, List.of(raise), skin, rig.pose(0, 1.999999), 0, null);

        assertArrayEquals(new float[] { 0.5f, 1, 0, 1, 1, 0 }, bent.positions(), 1e-4f);
        assertArrayEquals(new float[] { 0, 1, 0, -1, 0, 0 }, bent.normals(), 1e-4f);
    }
}
