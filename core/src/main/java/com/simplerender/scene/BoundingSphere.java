package com.simplerender.scene;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Bone;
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

    public static BoundingSphere of(PlacedObject object) {
        if (object.content() instanceof ObjectContent.Bones bones) {
            return around(object, bones.armature());
        }
        if (!(object.content() instanceof ObjectContent.Mesh mesh)) {
            return new BoundingSphere(object.position(), RADIUS_WITHOUT_MESH);
        }
        float[] m = object.modelMatrix();
        float largestScale = Math.max(new Vector3f(m[0], m[1], m[2]).length(),
                Math.max(new Vector3f(m[4], m[5], m[6]).length(), new Vector3f(m[8], m[9], m[10]).length()));
        return new BoundingSphere(Matrix4f.transformPoint(m, mesh.mesh().boundsCenter()),
                mesh.mesh().boundsRadius() * largestScale);
    }

    /** Around the ends of all bones in their pose. */
    private static BoundingSphere around(PlacedObject object, Armature armature) {
        float[][] moves = armature.moves();
        List<BoundingSphere> ends = new ArrayList<>();
        for (int i = 0; i < moves.length; i++) {
            float[] matrix = Matrix4f.multiply(object.world(), moves[i]);
            Bone bone = armature.bones().get(i);
            ends.add(new BoundingSphere(Matrix4f.transformPoint(matrix, bone.head()), 0));
            ends.add(new BoundingSphere(Matrix4f.transformPoint(matrix, bone.tail()), 0));
        }
        return enclosing(ends);
    }

    /**
     * As {@link #around}, but with meshes as their bones bend them, and with everywhere that the clips take the
     * objects, judged by a few moments of each.
     */
    public static BoundingSphere ofMovement(List<PlacedObject> objects) {
        // Only the spheres are kept: the posed meshes of all moments together could take much memory.
        List<BoundingSphere> spheres = new ArrayList<>(
                spheres(objects.stream().map(object -> object.bones() == null ? object : object.shownAt(0)).toList()));
        for (int i = 0; i < MOMENTS; i++) {
            for (PlacedObject object : objects) {
                if (object.object().isAnimated()) {
                    MeshMotion motion = object.object().motion();
                    double duration = motion.rig().clips().get(motion.clip()).duration();
                    spheres.add(of(object.shownAt(duration * i / MOMENTS)));
                }
            }
        }
        return enclosing(spheres);
    }

    /**
     * A sphere around all objects. Empty ones only count if there is nothing else. {@code objects} must not be
     * empty.
     */
    public static BoundingSphere around(List<PlacedObject> objects) {
        return enclosing(spheres(objects));
    }

    private static List<BoundingSphere> spheres(List<PlacedObject> objects) {
        List<PlacedObject> filled = objects.stream()
                .filter(object -> !(object.content() instanceof ObjectContent.Empty)).toList();
        return (filled.isEmpty() ? objects : filled).stream().map(BoundingSphere::of).toList();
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
