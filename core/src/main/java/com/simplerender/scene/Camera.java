package com.simplerender.scene;

import com.simplerender.math.Vector3f;

/**
 * First-person camera: a position plus yaw/pitch angles, and the lens settings.
 *
 * <p>Yaw -90° with pitch 0° looks down the -Z axis. The <b>pivot</b> is the point of interest:
 * {@link #orbit} turns around it, and the further away it is, the bigger the steps of
 * {@link #pan} and {@link #zoom}.
 */
public final class Camera {
    private static final float MAX_PITCH_DEGREES = 89.0f;
    /** Part of the distance to the pivot covered by one zoom step. */
    private static final float ZOOM_STEP = 0.12f;
    /** One zoom step goes at least as far as flying for this long, so the camera never creeps up to the pivot. */
    private static final float MIN_ZOOM_SECONDS = 0.05f;

    private Vector3f position;
    private Vector3f pivot;
    private float yawDegrees = -90.0f;
    private float pitchDegrees = 0.0f;
    private float moveSpeed = 2.0f;
    private final float fovDegrees = 60.0f;

    public Camera() {
        this(new Vector3f(0.0f, 0.0f, 5.0f));
    }

    public Camera(Vector3f position) {
        this.position = position;
        this.pivot = position.add(forward().scale(5.0f));
    }

    /** Turns the camera on the spot; pitch is clamped so it never flips over the vertical. */
    public void rotate(float deltaYawDegrees, float deltaPitchDegrees) {
        float distance = pivotDistance();
        turn(deltaYawDegrees, deltaPitchDegrees);
        pivot = position.add(forward().scale(distance));
    }

    public void move(float dx, float dy, float dz) {
        Vector3f offset = new Vector3f(dx, dy, dz);
        position = position.add(offset);
        pivot = pivot.add(offset);
    }

    public void setPivot(Vector3f pivot) {
        this.pivot = pivot;
    }

    /** Swings the camera around the pivot, which stays where it is in the image. */
    public void orbit(float deltaYawDegrees, float deltaPitchDegrees) {
        CameraSnapshot before = snapshot();
        Vector3f offset = pivot.subtract(position);
        turn(deltaYawDegrees, deltaPitchDegrees);
        CameraSnapshot after = snapshot();
        position = pivot
                .subtract(after.screenRight().scale(offset.dot(before.screenRight())))
                .subtract(after.screenUp().scale(offset.dot(before.screenUp())))
                .subtract(after.forward().scale(offset.dot(before.forward())));
    }

    /** Swings around the pivot until it looks from the side that a unit vector points to. */
    public void viewFrom(Vector3f side) {
        // Straight from above or below, the picture is turned like a map with -Z as north.
        boolean vertical = Math.abs(side.y()) > 0.999f;
        double yaw = vertical ? -90.0 : Math.toDegrees(Math.atan2(-side.z(), -side.x()));
        orbit((float) yaw - yawDegrees, (float) -Math.toDegrees(Math.asin(side.y())) - pitchDegrees);
    }

    /**
     * Shifts the camera sideways, up or down. The unit is the height of what is visible at the
     * pivot's distance, so things there follow the mouse exactly.
     */
    public void pan(float right, float up) {
        CameraSnapshot camera = snapshot();
        float visibleHeight = 2.0f * pivotDistance() * (float) Math.tan(Math.toRadians(fovDegrees / 2.0));
        Vector3f offset = camera.screenRight().scale(right * visibleHeight)
                .add(camera.screenUp().scale(up * visibleHeight));
        move(offset.x(), offset.y(), offset.z());
    }

    /** Moves along the view direction; negative steps move back. */
    public void zoom(float steps) {
        float smallestStep = moveSpeed * MIN_ZOOM_SECONDS;
        position = position.add(forward().scale(steps * Math.max(pivotDistance() * ZOOM_STEP, smallestStep)));
        if (pivot.subtract(position).dot(forward()) < smallestStep) {
            pivot = position.add(forward().scale(moveSpeed)); // passed it: carry on towards a new one
        }
    }

    /** Places the camera at {@code position}, facing {@code target}, which becomes the pivot. */
    public void lookAt(Vector3f position, Vector3f target) {
        Vector3f direction = target.subtract(position).normalize();
        this.position = position;
        pivot = target;
        yawDegrees = (float) Math.toDegrees(Math.atan2(direction.z(), direction.x()));
        pitchDegrees = 0.0f;
        turn(0.0f, (float) Math.toDegrees(Math.asin(direction.y())));
    }

    /** Moves the camera, without turning it, until {@code area} fills a view of the given shape. */
    public void frame(BoundingSphere area, float aspectRatio) {
        double halfHeight = Math.tan(Math.toRadians(fovDegrees / 2.0));
        double halfAngle = Math.atan(halfHeight * Math.min(aspectRatio, 1.0f));
        float distance = (float) (Math.max(area.radius(), 1e-3f) / Math.sin(halfAngle));
        pivot = area.center();
        position = pivot.subtract(forward().scale(distance));
    }

    public Vector3f position() {
        return position;
    }

    /** Everything about the camera that can change. */
    public CameraPose pose() {
        return new CameraPose(position, pivot, yawDegrees, pitchDegrees, moveSpeed);
    }

    public void setPose(CameraPose pose) {
        position = pose.position();
        pivot = pose.pivot();
        yawDegrees = pose.yawDegrees();
        pitchDegrees = Math.clamp(pose.pitchDegrees(), -MAX_PITCH_DEGREES, MAX_PITCH_DEGREES);
        moveSpeed = pose.moveSpeed();
    }

    /** Unit vector the camera looks along, computed from yaw and pitch. */
    public Vector3f forward() {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        return new Vector3f(
                (float) (Math.cos(yaw) * Math.cos(pitch)),
                (float) Math.sin(pitch),
                (float) (Math.sin(yaw) * Math.cos(pitch))).normalize();
    }

    public Vector3f up() {
        return new Vector3f(0.0f, 1.0f, 0.0f);
    }

    /** Movement speed in world units per second. */
    public float moveSpeed() {
        return moveSpeed;
    }

    public void setMoveSpeed(float moveSpeed) {
        this.moveSpeed = moveSpeed;
    }

    public CameraSnapshot snapshot() {
        // A huge model needs a farther far plane, a tiny one seen from nearby a closer near plane.
        float near = Math.min(0.1f, pivotDistance() * 0.02f);
        float far = Math.max(1000.0f, pivotDistance() * 20.0f);
        return new CameraSnapshot(position(), forward(), up(), fovDegrees, near, far);
    }

    private float pivotDistance() {
        return pivot.subtract(position).length();
    }

    private void turn(float deltaYawDegrees, float deltaPitchDegrees) {
        yawDegrees += deltaYawDegrees;
        pitchDegrees = Math.clamp(pitchDegrees + deltaPitchDegrees, -MAX_PITCH_DEGREES, MAX_PITCH_DEGREES);
    }
}
