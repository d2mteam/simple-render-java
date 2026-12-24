package com.simplerender.scene;

import com.simplerender.math.Vector3f;

/**
 * Where a {@link Camera} is and where it looks.
 *
 * @param pivot     the point that the camera orbits around
 * @param moveSpeed flying speed in world units per second
 */
public record CameraPose(Vector3f position, Vector3f pivot, float yawDegrees, float pitchDegrees, float moveSpeed) {
}
