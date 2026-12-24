package com.simplerender.scene;

import com.simplerender.animation.MeshMotion;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** A sphere around one or more objects in the world. Tells the camera what to look at. */
public record BoundingSphere(Vector3f center, float radius) {
    /** Lights and emitters have no size of their own; this frames them with some surroundings. */
    private static final float RADIUS_WITHOUT_MESH = 0.5f;
    /** How many moments of a clip stand for all of it. */
    private static final int MOMENTS = 12;

    public static BoundingSphere of(SceneObject object) {
        if (!(object.content() instanceof ObjectContent.Mesh mesh)) {
            return new BoundingSphere(object.transform().position(), RADIUS_WITHOUT_MESH);
        }
        float[] m = object.modelMatrix();
        float largestScale = Math.max(new Vector3f(m[0], m[1], m[2]).length(),
                Math.max(new Vector3f(m[4], m[5], m[6]).length(), new Vector3f(m[8], m[9], m[10]).length()));
        return new BoundingSphere(Matrix4f.transformPoint(m, mesh.mesh().boundsCenter()),
                mesh.mesh().boundsRadius() * largestScale);
    }

    /**
     * A sphere around all objects and everywhere that their clips take them, judged by a few moments of each.
     * {@code objects} must not be empty.
     */
    public static BoundingSphere ofMovement(List<SceneObject> objects) {
        // Only the spheres are kept: the posed meshes of all moments together could take much memory.
        List<BoundingSphere> spheres = new ArrayList<>(objects.stream().map(BoundingSphere::of).toList());
        for (int i = 0; i < MOMENTS; i++) {
            for (SceneObject object : objects) {
                if (object.isAnimated()) {
                    MeshMotion motion = object.motion();
                    double duration = motion.rig().clips().get(motion.clip()).duration();
                    spheres.add(of(object.shownAt(duration * i / MOMENTS)));
                }
            }
        }
        return enclosing(spheres);
    }

    /** A sphere around all objects. {@code objects} must not be empty. */
    public static BoundingSphere around(List<SceneObject> objects) {
        return enclosing(objects.stream().map(BoundingSphere::of).toList());
    }

    private static BoundingSphere enclosing(List<BoundingSphere> spheres) {
        Vector3f min = spheres.get(0).center();
        Vector3f max = min;
        for (BoundingSphere s : spheres) {
            Vector3f c = s.center;
            float r = s.radius;
            min = new Vector3f(
                    Math.min(min.x(), c.x() - r), Math.min(min.y(), c.y() - r), Math.min(min.z(), c.z() - r));
            max = new Vector3f(
                    Math.max(max.x(), c.x() + r), Math.max(max.y(), c.y() + r), Math.max(max.z(), c.z() + r));
        }
        Vector3f middle = min.add(max).scale(0.5f);
        float radius = 0.0f;
        for (BoundingSphere s : spheres) {
            radius = Math.max(radius, s.center.subtract(middle).length() + s.radius);
        }
        return new BoundingSphere(middle, radius);
    }
}
