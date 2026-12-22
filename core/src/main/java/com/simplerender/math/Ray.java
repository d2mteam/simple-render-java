package com.simplerender.math;

/** A half line from {@code origin}. {@code direction} is a unit vector, so distances along it are world units. */
public record Ray(Vector3f origin, Vector3f direction) {

    public Vector3f at(float distance) {
        return origin.add(direction.scale(distance));
    }
}
