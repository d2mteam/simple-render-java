package com.simplerender.scene;

import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import java.util.Optional;

/**
 * Converts between the world and the pixels of a view: x runs to the right, y runs down, and
 * (0, 0) is the top left corner.
 */
public record ViewMapping(CameraSnapshot camera, double width, double height) {

    /** A position in the view, in pixels. */
    public record Point(double x, double y) {
    }

    /** A straight line in the view, in pixels. */
    public record Line(Point from, Point to) {
    }

    /** Where a point in the world appears, or nothing if it is behind the camera; maybe outside the view. */
    public Optional<Point> project(Vector3f world) {
        return depth(world) < camera.nearPlane() ? Optional.empty() : Optional.of(projectInFront(world));
    }

    /** Like {@link #project} for a line; the part behind the camera is cut off. */
    public Optional<Line> projectLine(Vector3f from, Vector3f to) {
        float near = camera.nearPlane();
        float fromDepth = depth(from);
        float toDepth = depth(to);
        if (fromDepth < near && toDepth < near) {
            return Optional.empty();
        }
        Vector3f atNearPlane = from.add(to.subtract(from).scale((near - fromDepth) / (toDepth - fromDepth)));
        return Optional.of(new Line(
                projectInFront(fromDepth < near ? atNearPlane : from),
                projectInFront(toDepth < near ? atNearPlane : to)));
    }

    /**
     * World space to pixels as a matrix (column-major), for many points at once. A result (x, y, 0, w) means the
     * pixel (x / w, y / w); w is the distance from the camera, measured along the view direction.
     */
    public float[] matrix() {
        Vector3f eye = camera.position();
        Vector3f w = camera.forward();
        Vector3f x = camera.screenRight().scale((float) focalLength()).add(w.scale((float) width / 2));
        Vector3f y = camera.screenUp().scale((float) -focalLength()).add(w.scale((float) height / 2));
        return new float[] {
                x.x(), y.x(), 0.0f, w.x(),
                x.y(), y.y(), 0.0f, w.y(),
                x.z(), y.z(), 0.0f, w.z(),
                -x.dot(eye), -y.dot(eye), 0.0f, -w.dot(eye),
        };
    }

    /** The line of sight through a pixel. */
    public Ray rayThrough(double x, double y) {
        double focalLength = focalLength();
        Vector3f direction = camera.forward()
                .add(camera.screenRight().scale((float) ((x - width / 2) / focalLength)))
                .add(camera.screenUp().scale((float) ((height / 2 - y) / focalLength)));
        return new Ray(camera.position(), direction.normalize());
    }

    /** The point under a pixel that is as deep in the image as {@code reference}. */
    public Vector3f pointAtDepthOf(Vector3f reference, double x, double y) {
        Ray ray = rayThrough(x, y);
        return ray.at(depth(reference) / ray.direction().dot(camera.forward()));
    }

    /** Size of one pixel in world units, for something as deep in the image as {@code reference}. */
    public double pixelSizeAt(Vector3f reference) {
        return depth(reference) / focalLength();
    }

    /** Distance from the camera, measured along the view direction. */
    private float depth(Vector3f world) {
        return world.subtract(camera.position()).dot(camera.forward());
    }

    private Point projectInFront(Vector3f world) {
        Vector3f offset = world.subtract(camera.position());
        double scale = focalLength() / depth(world);
        return new Point(
                width / 2 + offset.dot(camera.screenRight()) * scale,
                height / 2 - offset.dot(camera.screenUp()) * scale);
    }

    /** Distance, in pixels, at which the image plane would have to be to fill the field of view. */
    private double focalLength() {
        return height / 2 / Math.tan(Math.toRadians(camera.fovDegrees()) / 2);
    }
}
