package com.simplerender.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.simplerender.math.Vector3f;
import org.junit.jupiter.api.Test;

class CameraControllerTest {
    private final CameraController controller = new CameraController();

    @Test
    void forwardKeyMovesAlongViewDirectionAtMoveSpeed() {
        Camera camera = new Camera(Vector3f.ZERO);
        camera.setMoveSpeed(2.0f);
        controller.update(camera, 0.5f,
                new InputState(true, false, false, false, false, false, 0, 0, 0, 0, 0, 0, 0));
        assertEquals(0.0f, camera.position().subtract(new Vector3f(0, 0, -1)).length(), 1e-4f);
    }

    @Test
    void orbitKeepsThePivotWhereItIsInTheImage() {
        Camera camera = new Camera();
        Vector3f pivot = new Vector3f(1.0f, 0.5f, 1.0f);
        camera.setPivot(pivot);
        ViewMapping.Point before = new ViewMapping(camera.snapshot(), 800, 500).project(pivot).orElseThrow();
        controller.update(camera, 0.0f,
                new InputState(false, false, false, false, false, false, 0, 0, 200, 90, 0, 0, 0));
        ViewMapping.Point after = new ViewMapping(camera.snapshot(), 800, 500).project(pivot).orElseThrow();
        assertEquals(before.x(), after.x(), 0.05);
        assertEquals(before.y(), after.y(), 0.05);
    }
}
