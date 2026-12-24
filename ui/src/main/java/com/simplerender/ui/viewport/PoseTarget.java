package com.simplerender.ui.viewport;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Bone;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Rotations;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.SceneObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Bones of an armature that are posed together. What hangs on them follows by itself, and so do the meshes. */
final class PoseTarget implements Transformation.Target {
    /**
     * One of the bones.
     *
     * @param place     its pose
     * @param connected whether it begins where its parent ends; then it can turn there, but not go away
     * @param tail      where it ends in the world
     */
    private record Item(Bone bone, WorldTransform place, boolean connected, Vector3f tail) {
        /** With the way to the tail turned so that it leads to {@code goal}. */
        Transform pointedAt(Vector3f goal) {
            Vector3f from = tail.subtract(place.position());
            Vector3f to = goal.subtract(place.position());
            Vector3f axis = from.cross(to);
            if (axis.length() == 0.0f) {
                return bone.pose();
            }
            double angle = Math.toDegrees(Math.atan2(axis.length(), from.dot(to)));
            return place.rotated(place.position(), Rotations.axisAngle(axis.normalize(), angle));
        }
    }

    private final SceneObject original;
    private final Armature armature;
    private final List<Item> items = new ArrayList<>();
    private final Vector3f center;

    /**
     * @param placed the object with the bones
     * @param ids    of the bones, not empty; those that hang on others among them only follow
     * @param kind   what is going to happen
     */
    PoseTarget(PlacedObject placed, Set<Integer> ids, Transformation.Kind kind) {
        original = placed.object();
        armature = ((ObjectContent.Bones) original.content()).armature();
        float[][] moves = armature.moves();
        Vector3f sum = Vector3f.ZERO;
        for (Bone bone : armature.topmost(ids)) {
            float[] parentMove = armature.find(bone.parent())
                    .map(parent -> moves[armature.bones().indexOf(parent)]).orElse(Matrix4f.identity());
            float[] toWorld = Matrix4f.multiply(placed.world(), Armature.frame(bone, parentMove));
            Item item = new Item(bone, WorldTransform.of(bone.pose(), toWorld), armature.isConnected(bone),
                    Matrix4f.transformPoint(Matrix4f.multiply(placed.world(),
                            moves[armature.bones().indexOf(bone)]), bone.tail()));
            items.add(item);
            // The mouse pulls at the end of a bone that cannot go away.
            boolean pulled = kind == Transformation.Kind.MOVE && item.connected();
            sum = sum.add(pulled ? item.tail() : item.place().position());
        }
        center = sum.scale(1.0f / items.size());
    }

    @Override
    public Vector3f center() {
        return center;
    }

    @Override
    public List<SceneObject> originals() {
        return List.of(original);
    }

    @Override
    public List<SceneObject> moved(Vector3f delta) {
        return changed(item -> item.connected() ? item.pointedAt(item.tail().add(delta)) : item.place().moved(delta));
    }

    @Override
    public List<SceneObject> rotated(float[] turn) {
        return changed(item -> item.place().rotated(center, turn));
    }

    @Override
    public List<SceneObject> scaled(Vector3f axis, float factor) {
        return changed(item -> item.place().scaled(center, axis, factor));
    }

    private List<SceneObject> changed(Function<Item, Transform> change) {
        Armature result = armature;
        for (Item item : items) {
            Transform pose = change.apply(item);
            result = result.with(item.bone().withPose(
                    item.connected() ? pose.withPosition(item.bone().pose().position()) : pose));
        }
        return List.of(original.withContent(new ObjectContent.Bones(result)));
    }
}
