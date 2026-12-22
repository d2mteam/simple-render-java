package com.simplerender.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import java.util.List;
import org.junit.jupiter.api.Test;

class PickerTest {
    private static final Ray DOWN_MINUS_Z = new Ray(new Vector3f(0, 0, 10), new Vector3f(0, 0, -1));

    @Test
    void distancesAreInWorldUnitsForScaledAndRotatedObjects() {
        // 45° around Y turns an edge of the cube towards the camera; the import matrix doubles its size.
        float[] twice = { 2, 0, 0, 0, 0, 2, 0, 0, 0, 0, 2, 0, 0, 0, 0, 1 };
        SceneObject cube = SceneObject.mesh("cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, twice)
                .withTransform(new Transform(Vector3f.ZERO, new Vector3f(0, 45, 0), new Vector3f(3, 3, 3)));
        assertEquals(10 - 3 * Math.sqrt(2), Picker.pick(DOWN_MINUS_Z, List.of(cube)).orElseThrow().distance(), 1e-3);
    }
}
