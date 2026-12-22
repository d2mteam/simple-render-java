package com.simplerender.scene;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.Optional;

/** Finds the mesh that a line of sight hits first, for selecting objects with the mouse. */
public final class Picker {
    /** @param distance from the start of the ray, in world units */
    public record Hit(SceneObject object, float distance) {
    }

    private Picker() {
    }

    /** The nearest visible mesh on the ray. Triangles count from both sides. */
    public static Optional<Hit> pick(Ray ray, List<SceneObject> objects) {
        Hit nearest = null;
        for (SceneObject object : objects) {
            if (object.visible() && object.content() instanceof ObjectContent.Mesh mesh) {
                float distance = distance(ray, mesh.mesh(), object.modelMatrix());
                if (distance < (nearest == null ? Float.POSITIVE_INFINITY : nearest.distance())) {
                    nearest = new Hit(object, distance);
                }
            }
        }
        return Optional.ofNullable(nearest);
    }

    /** Distance to the mesh, or infinity if the ray misses it. */
    private static float distance(Ray ray, MeshData mesh, float[] modelMatrix) {
        float[] toLocal;
        try {
            toLocal = Matrix4f.invert(modelMatrix);
        } catch (ArithmeticException e) {
            return Float.POSITIVE_INFINITY; // scaled to nothing, so there is nothing to click on
        }
        // The ray moves into the mesh's space instead of every triangle into the world. Its direction is
        // not normalised there, so distances along it are still world units.
        Vector3f origin = Matrix4f.transformPoint(toLocal, ray.origin());
        Vector3f direction = Matrix4f.transformDirection(toLocal, ray.direction());
        return hitsBounds(origin, direction, mesh)
                ? nearestTriangle(origin, direction, mesh.positionBuffer(), mesh.indexBuffer())
                : Float.POSITIVE_INFINITY;
    }

    private static boolean hitsBounds(Vector3f origin, Vector3f direction, MeshData mesh) {
        Vector3f toCenter = mesh.boundsCenter().subtract(origin);
        float radius = mesh.boundsRadius() * 1.001f + 1e-6f; // a little slack for rounding errors
        float squaredLength = direction.dot(direction);
        float nearestT = Math.max(toCenter.dot(direction) / squaredLength, 0.0f);
        Vector3f miss = toCenter.subtract(direction.scale(nearestT));
        return miss.dot(miss) <= radius * radius;
    }

    /** Möller-Trumbore intersection with every triangle; plain floats, because meshes can have millions. */
    private static float nearestTriangle(Vector3f origin, Vector3f direction, FloatBuffer positions,
            IntBuffer indices) {
        float dx = direction.x();
        float dy = direction.y();
        float dz = direction.z();
        float nearest = Float.POSITIVE_INFINITY;
        for (int i = 0; i + 2 < indices.limit(); i += 3) {
            int a = indices.get(i) * 3;
            int b = indices.get(i + 1) * 3;
            int c = indices.get(i + 2) * 3;
            float ax = positions.get(a);
            float ay = positions.get(a + 1);
            float az = positions.get(a + 2);
            float e1x = positions.get(b) - ax;
            float e1y = positions.get(b + 1) - ay;
            float e1z = positions.get(b + 2) - az;
            float e2x = positions.get(c) - ax;
            float e2y = positions.get(c + 1) - ay;
            float e2z = positions.get(c + 2) - az;

            float px = dy * e2z - dz * e2y;
            float py = dz * e2x - dx * e2z;
            float pz = dx * e2y - dy * e2x;
            float determinant = e1x * px + e1y * py + e1z * pz;
            if (determinant == 0.0f) {
                continue; // the ray runs along the triangle
            }
            float tx = origin.x() - ax;
            float ty = origin.y() - ay;
            float tz = origin.z() - az;
            float u = (tx * px + ty * py + tz * pz) / determinant;
            if (u < 0.0f || u > 1.0f) {
                continue;
            }
            float qx = ty * e1z - tz * e1y;
            float qy = tz * e1x - tx * e1z;
            float qz = tx * e1y - ty * e1x;
            float v = (dx * qx + dy * qy + dz * qz) / determinant;
            if (v < 0.0f || u + v > 1.0f) {
                continue;
            }
            float t = (e2x * qx + e2y * qy + e2z * qz) / determinant;
            if (t > 0.0f && t < nearest) {
                nearest = t;
            }
        }
        return nearest;
    }
}
