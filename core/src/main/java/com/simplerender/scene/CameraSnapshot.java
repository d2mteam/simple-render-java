package com.simplerender.scene;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;

/**
 * Read-only copy of the camera for one frame.
 *
 * @param fovDegrees vertical field of view
 */
public record CameraSnapshot(
        Vector3f position,
        Vector3f forward,
        Vector3f up,
        float fovDegrees,
        float nearPlane,
        float farPlane) {

    /** World space to camera space (column-major). */
    public float[] viewMatrix() {
        return Matrix4f.lookAt(position, position.add(forward), up);
    }

    /** Camera space to clip space (column-major). */
    public float[] projectionMatrix(float aspectRatio) {
        return Matrix4f.perspective((float) Math.toRadians(fovDegrees), aspectRatio, nearPlane, farPlane);
    }

    /** Unit vector that points to the right in the image. */
    public Vector3f screenRight() {
        return forward.cross(up).normalize();
    }

    /** Unit vector that points up in the image; tilted away from {@link #up} when the camera looks up or down. */
    public Vector3f screenUp() {
        return screenRight().cross(forward);
    }
}
