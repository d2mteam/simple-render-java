package com.simplerender.scene;

import com.simplerender.math.Vector3f;

/**
 * Applies the user's input to the camera: look around, orbit, pan and zoom with the mouse; fly
 * along the view direction, sideways, and up and down along the world Y axis with the keys.
 */
public final class CameraController {
    private static final float MOUSE_SENSITIVITY = 0.25f; // degrees per pixel

    public void update(Camera camera, float deltaSeconds, InputState input) {
        if (input.lookX() != 0.0 || input.lookY() != 0.0) {
            camera.rotate(degrees(input.lookX()), degrees(-input.lookY()));
        }
        if (input.orbitX() != 0.0 || input.orbitY() != 0.0) {
            camera.orbit(degrees(input.orbitX()), degrees(-input.orbitY()));
        }
        if (input.panX() != 0.0 || input.panY() != 0.0) {
            camera.pan((float) -input.panX(), (float) input.panY()); // drag the scene, not the camera
        }
        if (input.zoom() != 0.0) {
            camera.zoom((float) input.zoom());
        }
        fly(camera, deltaSeconds, input);
    }

    private static void fly(Camera camera, float deltaSeconds, InputState input) {
        // "Right" is always horizontal, so strafing never changes height.
        Vector3f direction = camera.forward().scale(axis(input.forward(), input.backward()))
                .add(camera.snapshot().screenRight().scale(axis(input.right(), input.left())))
                .add(camera.up().scale(axis(input.up(), input.down())))
                .normalize(); // so moving diagonally is not faster
        Vector3f step = direction.scale(camera.moveSpeed() * deltaSeconds);
        camera.move(step.x(), step.y(), step.z());
    }

    private static float axis(boolean positive, boolean negative) {
        return (positive ? 1.0f : 0.0f) - (negative ? 1.0f : 0.0f);
    }

    private static float degrees(double pixels) {
        return (float) pixels * MOUSE_SENSITIVITY;
    }
}
