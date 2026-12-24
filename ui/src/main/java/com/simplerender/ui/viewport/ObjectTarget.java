package com.simplerender.ui.viewport;

import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import java.util.List;
import java.util.function.Function;

/**
 * Whole objects that are transformed together. Several objects turn and scale around their common centre. What
 * belongs to them follows by itself.
 */
record ObjectTarget(List<Item> items, Vector3f center) implements Transformation.Target {

    /** One of the objects, with its transform. */
    private record Item(SceneObject object, WorldTransform place) {
    }

    /** @param objects not empty */
    static ObjectTarget of(SceneTree tree, List<SceneObject> objects) {
        List<Item> items = tree.topmost(objects).stream().map(object ->
                new Item(object, WorldTransform.of(object.transform(), tree.world(object.parent())))).toList();
        return new ObjectTarget(items, center(tree, objects));
    }

    /** The middle between some objects. Those that belong to others among them do not count. */
    static Vector3f center(SceneTree tree, List<SceneObject> objects) {
        List<SceneObject> topmost = tree.topmost(objects);
        return topmost.stream().map(object -> tree.place(object).position()).reduce(Vector3f.ZERO, Vector3f::add)
                .scale(1.0f / topmost.size());
    }

    @Override
    public List<SceneObject> originals() {
        return items.stream().map(Item::object).toList();
    }

    @Override
    public List<SceneObject> moved(Vector3f delta) {
        return changed(place -> place.moved(delta));
    }

    @Override
    public List<SceneObject> rotated(float[] turn) {
        return changed(place -> place.rotated(center, turn));
    }

    @Override
    public List<SceneObject> scaled(Vector3f axis, float factor) {
        return changed(place -> place.scaled(center, axis, factor));
    }

    private List<SceneObject> changed(Function<WorldTransform, Transform> change) {
        return items.stream().map(item -> item.object().withTransform(change.apply(item.place()))).toList();
    }
}
