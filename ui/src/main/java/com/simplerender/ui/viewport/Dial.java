package com.simplerender.ui.viewport;

import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ViewMapping;

/**
 * A ring that is turned with the mouse: the place where it was taken follows the mouse around the axis. Seen nearly
 * from its edge, a ring looks like a line; then it turns like a wheel that rolls along this line.
 */
final class Dial {
    /** The sine of the angle to the plane of a ring from which it counts as seen from its edge: 12 degrees. */
    private static final double EDGE_ON = 0.2;

    private final ViewMapping view;
    private final Vector3f center;
    private final Vector3f axis;
    private final Vector3f front; // from the centre to the place on the ring that is nearest to the viewer
    private final Vector3f next;  // a quarter turn further
    private final boolean edgeOn;
    private final double pixels;  // the radius of the ring
    private double lastAngle;
    private double turned;

    /**
     * @param axis   a unit vector
     * @param pixels the radius of the ring on the screen
     * @param x      where the mouse takes it
     */
    Dial(ViewMapping view, Vector3f center, Vector3f axis, double pixels, double x, double y) {
        this.view = view;
        this.center = center;
        this.axis = axis;
        this.pixels = pixels;
        front = front(view, center, axis);
        next = axis.cross(front);
        edgeOn = Math.abs(toViewer(view, center).dot(axis)) < EDGE_ON;
        lastAngle = angleAt(x, y);
    }

    static Vector3f toViewer(ViewMapping view, Vector3f center) {
        return view.camera().position().subtract(center).normalize();
    }

    /** The unit vector across {@code axis} that points at the viewer as far as possible. */
    static Vector3f front(ViewMapping view, Vector3f center, Vector3f axis) {
        Vector3f toViewer = toViewer(view, center);
        Vector3f across = toViewer.subtract(axis.scale(toViewer.dot(axis)));
        return across.length() < 1e-3f ? axis.anyPerpendicular() : across.normalize();
    }

    /** How far the ring has turned since the start, counter-clockwise when looking against the axis. */
    double degrees() {
        return turned;
    }

    void turnTo(double x, double y) {
        double angle = angleAt(x, y);
        if (!Double.isNaN(angle)) {
            // The short way round, so that crossing 180 degrees is smooth.
            turned += edgeOn ? angle - lastAngle : Math.IEEEremainder(angle - lastAngle, 360.0);
            lastAngle = angle;
        }
    }

    /** Degrees on the ring, or not a number if the line of sight misses its plane. */
    private double angleAt(double x, double y) {
        if (edgeOn) {
            return Math.toDegrees(view.pointAtDepthOf(center, x, y).subtract(center).dot(next)
                    / (pixels * view.pixelSizeAt(center)));
        }
        Ray ray = view.rayThrough(x, y);
        double distance = center.subtract(ray.origin()).dot(axis) / ray.direction().dot(axis);
        if (!(distance > 0.0) || Double.isInfinite(distance)) {
            return Double.NaN;
        }
        Vector3f place = ray.at((float) distance).subtract(center);
        return Math.toDegrees(Math.atan2(place.dot(next), place.dot(front)));
    }
}
