package com.simplerender.animation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.animation.Armature.Joint;
import com.simplerender.animation.ArmatureOperations.Edited;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ArmatureTest {
    private final Armature human = PrimitiveArmatures.human();

    @Test
    void bonesBendWhatIsCloseToThem() {
        Armature rest = new Armature(List.of(
                new Bone(4, Bone.NO_PARENT, "Lower", Vector3f.ZERO, new Vector3f(0, 1, 0), Transform.IDENTITY),
                new Bone(7, 4, "Upper", new Vector3f(0, 1, 0), new Vector3f(0, 2, 0), Transform.IDENTITY)));
        MeshData tube = tube(20, 2);
        float[] place = Matrix4f.identity();
        Binding all = new Binding(place, Binding.ALL_BONES);
        assertSame(tube, all.bend(tube, rest, place));

        // The upper half falls over to the side: from +Y to -X.
        Armature posed = rest.with(rest.bones().get(1)
                .withPose(Transform.IDENTITY.withRotation(new Vector3f(0, 0, 90))));
        float[] before = tube.positions();
        float[] bent = all.bend(tube, posed, place).positions();
        float[] stiff = new Binding(place, 7).bend(tube, posed, place).positions();
        for (int i = 0; i < before.length; i += 3) {
            float[] turned = { 1 - before[i + 1], 1 + before[i], before[i + 2] };
            float[] straight = { before[i], before[i + 1], before[i + 2] };
            float[] result = { bent[i], bent[i + 1], bent[i + 2] };
            if (Math.abs(before[i + 1] - 1) > 0.4f) { // not close to the joint, where the two share the vertices
                assertArrayEquals(before[i + 1] > 1 ? turned : straight, result, 0.02f);
            }
            assertArrayEquals(turned, new float[] { stiff[i], stiff[i + 1], stiff[i + 2] }, 1e-5f);
        }

        // Poses of the same mesh take turns in one buffer; another one has other triangles.
        Object key = all.bend(tube, posed, place).key();
        Armature more = posed.with(rest.bones().get(0).withPose(Transform.at(1, 0, 0)));
        assertSame(key, all.bend(tube, more, place).key());
        assertNotSame(key, all.bend(tube(10, 2), more, place).key());
    }

    @Test
    void whatHangsOnABoneStaysWithIt() {
        Bone arm = named(human, "Lower arm.L");
        Set<Joint> selected = Set.of(human.headOf(arm), Armature.tailOf(arm));

        Armature without = ArmatureOperations.delete(human, selected).orElseThrow().armature();
        assertEquals(human.bones().size() - 1, without.bones().size());
        assertEquals(named(human, "Upper arm.L").id(), named(without, "Hand.L").parent());

        Armature cut = ArmatureOperations.subdivide(human, selected).orElseThrow().armature();
        assertEquals(named(cut, "Lower arm 2.L").id(), named(cut, "Hand.L").parent());
        assertTrue(cut.isConnected(named(cut, "Hand.L")));

        Edited longer = ArmatureOperations.extrude(human, selected).orElseThrow(); // only at the end of the bone
        Bone added = named(longer.armature(), "Lower arm 2.L");
        assertEquals(Set.of(Armature.tailOf(added)), longer.selection());
        assertEquals(arm.id(), added.parent());
        assertEquals(arm.tail(), added.head());
    }

    @Test
    void aMirroredBoneIsTheSameOnTheOtherSide() {
        assertEquals(19, human.bones().size()); // made from one side
        Vector3f far = new Vector3f(1.5f, 1, 0.2f);
        Armature changed = human.withJoints(Set.of(Armature.tailOf(named(human, "Hand.L"))), place -> far);
        // Also if both sides are selected, the left one stays as it is.
        Armature mirrored = ArmatureOperations.mirror(changed, changed.joints()).orElseThrow().armature();
        assertEquals(19, mirrored.bones().size());
        assertEquals(far, named(mirrored, "Hand.L").tail());
        assertEquals(new Vector3f(-1.5f, 1, 0.2f), named(mirrored, "Hand.R").tail());
        assertEquals("Lower arm.R", mirrored.find(named(mirrored, "Hand.R").parent()).orElseThrow().name());
    }

    private static Bone named(Armature armature, String name) {
        return armature.bones().stream().filter(bone -> bone.name().equals(name)).findFirst().orElseThrow();
    }

    /** Four thin walls around the Y axis, from y = 0 up. */
    private static MeshData tube(int rings, float height) {
        float[] positions = new float[(rings + 1) * 4 * 3];
        float[] normals = new float[positions.length];
        int[] indices = new int[rings * 4 * 6];
        for (int v = 0; v < (rings + 1) * 4; v++) {
            double angle = Math.PI / 2 * (v % 4);
            normals[v * 3] = (float) Math.cos(angle);
            normals[v * 3 + 2] = (float) -Math.sin(angle);
            positions[v * 3] = 0.1f * normals[v * 3];
            positions[v * 3 + 1] = height * (v / 4) / rings;
            positions[v * 3 + 2] = 0.1f * normals[v * 3 + 2];
        }
        for (int i = 0; i < rings * 4; i++) {
            int next = i % 4 == 3 ? i - 3 : i + 1;
            int[] corners = { i, next, next + 4, i, next + 4, i + 4 };
            System.arraycopy(corners, 0, indices, i * 6, 6);
        }
        return new MeshData(positions, normals, null, indices);
    }
}
