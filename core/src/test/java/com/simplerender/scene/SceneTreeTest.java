package com.simplerender.scene;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import java.util.List;
import org.junit.jupiter.api.Test;

class SceneTreeTest {
    private final SceneObject car = SceneObject.empty("car", Transform.at(10, 0, 0)
            .withRotation(new Vector3f(0, 90, 0)).withScale(new Vector3f(2, 2, 2)));
    private final SceneObject wheel = cube("wheel").withTransform(Transform.at(1, 0, 0)).withParent(car.id());
    private final SceneObject nut = cube("nut").withTransform(Transform.at(0, 1, 0)).withParent(wheel.id());

    @Test
    void aParentTakesItsBranchAlong() {
        SceneTree tree = new SceneTree(List.of(nut, wheel, car)); // in any order
        // 1 to the right of the car is 2 to the back of the world, because it is turned and twice as large.
        assertClose(new Vector3f(10, 0, -2), tree.place(wheel).position());
        assertClose(new Vector3f(10, 2, -2), tree.place(nut).position());
        assertEquals(List.of(car, wheel, nut), tree.branch(car));
        assertEquals(List.of(car), tree.topmost(List.of(nut, car, wheel)));

        SceneTree hidden = new SceneTree(List.of(nut, wheel, car.withVisible(false)));
        assertFalse(hidden.isShown(nut));
    }

    @Test
    void anotherParentLeavesAnObjectWhereItIs() {
        SceneObject other = SceneObject.empty("other", new Transform(new Vector3f(1, 2, 3), new Vector3f(20, 30, 40),
                new Vector3f(1, 3, 0.5f))); // stretched, so that the wheel is slanted in it
        SceneTree tree = new SceneTree(List.of(car, wheel, nut, other));
        SceneObject moved = tree.moveTo(wheel, other.id());
        assertEquals(other.id(), moved.parent());
        assertArrayEquals(tree.place(wheel).modelMatrix(), tree.place(moved).modelMatrix(), 1e-4f);

        SceneObject free = tree.moveTo(nut, SceneObject.NO_PARENT);
        assertEquals(new Vector3f(2, 2, 2), free.transform().scale());
        assertArrayEquals(tree.place(nut).world(), free.transform().matrix(), 1e-5f);
    }

    @Test
    void aMatrixBecomesATransformWithTheAnglesThatAreClosest() {
        Transform mirrored = new Transform(new Vector3f(1, 2, 3), new Vector3f(190, 20, -30), new Vector3f(2, 3, -4));
        Transform read = Transform.of(mirrored.matrix(), new Vector3f(180, 0, 0));
        assertClose(mirrored.rotationDegrees(), read.rotationDegrees());
        assertClose(mirrored.scale(), read.scale());
        assertNull(read.remainder(mirrored.matrix()));
    }

    private static SceneObject cube(String name) {
        return SceneObject.mesh(name, PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null);
    }

    private static void assertClose(Vector3f expected, Vector3f actual) {
        assertEquals(0, expected.subtract(actual).length(), 1e-3, actual.toString());
    }
}
