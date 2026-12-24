package com.simplerender.scene;

import com.simplerender.animation.Binding;
import com.simplerender.math.Matrix4f;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Which objects belong to which others, and where that puts them in the world. Immutable: made from the objects as
 * they are at one moment.
 *
 * <p>An object whose parent is not among them counts as one without a parent.
 */
public final class SceneTree {
    /** @param shown whether the object and all that it belongs to are switched on */
    private record Place(float[] world, boolean shown) {
    }

    private static final Place WORLD = new Place(Matrix4f.identity(), true);

    private final Map<Long, SceneObject> objects = new LinkedHashMap<>();
    private final Map<Long, List<SceneObject>> children = new HashMap<>();
    private final Map<Long, Place> places = new HashMap<>();

    /** @param objects in the order in which the children of an object are listed; each may come before its parent */
    public SceneTree(List<SceneObject> objects) {
        objects.forEach(object -> this.objects.put(object.id(), object));
        objects.forEach(object -> children.computeIfAbsent(parentOf(object), id -> new ArrayList<>()).add(object));
        Deque<SceneObject> next = new ArrayDeque<>(roots());
        while (!next.isEmpty()) { // from the top down, as deep as it may go
            SceneObject object = next.pop();
            Place parent = placeOf(object.parent());
            places.put(object.id(), new Place(Matrix4f.multiply(parent.world(), object.transform().matrix()),
                    parent.shown() && object.visible()));
            next.addAll(children(object.id()));
        }
    }

    private long parentOf(SceneObject object) {
        return objects.containsKey(object.parent()) ? object.parent() : SceneObject.NO_PARENT;
    }

    private Place placeOf(long id) {
        return places.getOrDefault(id, WORLD);
    }

    // ---- What belongs to what ---------------------------------------------------------------

    /** The objects that belong to no other. */
    public List<SceneObject> roots() {
        return children(SceneObject.NO_PARENT);
    }

    /** What belongs directly to the object with this id. */
    public List<SceneObject> children(long id) {
        return children.getOrDefault(id, List.of());
    }

    public Optional<SceneObject> parent(SceneObject object) {
        return Optional.ofNullable(objects.get(object.parent()));
    }

    /** The bones that bend an object if it is a mesh bound to some: the closest ones that it belongs to. */
    public Optional<SceneObject> armature(SceneObject object) {
        Optional<SceneObject> above = parent(object);
        while (above.isPresent() && !(above.get().content() instanceof ObjectContent.Bones)) {
            above = parent(above.get());
        }
        return above;
    }

    /**
     * A mesh that follows the bones that it belongs to from now on. It loses such a tie if it belongs to none;
     * anything else, and a mesh that already moves by itself, stays as it is.
     *
     * @param bone the only one to follow, or {@link Binding#ALL_BONES}
     */
    public SceneObject bound(SceneObject object, int bone) {
        if (!(object.content() instanceof ObjectContent.Mesh mesh) || mesh.motion() != null) {
            return object;
        }
        Binding binding = null;
        Optional<SceneObject> armature = armature(object);
        if (armature.isPresent()) {
            try {
                binding = new Binding(Matrix4f.multiply(Matrix4f.invert(world(armature.get().id())),
                        place(object).modelMatrix()), bone);
            } catch (ArithmeticException e) {
                // The bones are scaled to nothing: there is nothing to follow.
            }
        }
        return object.withContent(mesh.withBinding(binding));
    }

    /** An object and everything below it, parents before their children. */
    public List<SceneObject> branch(SceneObject top) {
        List<SceneObject> branch = new ArrayList<>(List.of(top));
        for (int i = 0; i < branch.size(); i++) {
            branch.addAll(children(branch.get(i).id()));
        }
        return branch;
    }

    /** Whether the object with an id is {@code top} or belongs to it, directly or not. */
    public boolean isInBranch(long id, SceneObject top) {
        Optional<SceneObject> object = Optional.ofNullable(objects.get(id));
        while (object.isPresent() && object.get().id() != top.id()) {
            object = parent(object.get());
        }
        return object.isPresent();
    }

    /** The objects without those that belong, directly or not, to another one of them. */
    public List<SceneObject> topmost(Collection<SceneObject> some) {
        Set<Long> ids = new HashSet<>();
        some.forEach(object -> ids.add(object.id()));
        return some.stream().filter(object -> {
            Optional<SceneObject> above = parent(object);
            while (above.isPresent() && !ids.contains(above.get().id())) {
                above = parent(above.get());
            }
            return above.isEmpty();
        }).toList();
    }

    /**
     * Some objects with all that belongs to them, but without what they belong to themselves. They stay where they
     * are in the world, and meshes whose bones are not among them keep the shape that those have given them.
     */
    public List<SceneObject> cutOut(Collection<SceneObject> some) {
        List<SceneObject> result = new ArrayList<>();
        for (SceneObject top : topmost(some)) {
            List<SceneObject> branch = branch(top);
            branch.replaceAll(object -> object.binding() == null
                    || armature(object).filter(bones -> isInBranch(bones.id(), top)).isPresent()
                    ? object : place(object).stillAt(0));
            branch.set(0, moveTo(branch.getFirst(), SceneObject.NO_PARENT));
            result.addAll(branch);
        }
        return result;
    }

    /** Whether no loop of parents keeps an object from being part of the world. */
    public boolean isComplete() {
        return places.size() == objects.size();
    }

    // ---- Places -----------------------------------------------------------------------------

    /** Whether an object can be seen: it and everything that it belongs to are visible. */
    public boolean isShown(SceneObject object) {
        return placeOf(object.id()).shown();
    }

    /** Column-major matrix from the space of the object with this id to the world; for no object, the identity. */
    public float[] world(long id) {
        return placeOf(id).world();
    }

    /** Where an object is, or would be if it were changed to this version. */
    public PlacedObject place(SceneObject object) {
        return place(object, Matrix4f.multiply(world(object.parent()), object.transform().matrix()));
    }

    private PlacedObject place(SceneObject object, float[] world) {
        PlacedObject bones = object.binding() == null ? null
                : armature(object).map(above -> new PlacedObject(above, world(above.id()), null)).orElse(null);
        return new PlacedObject(object, world, bones);
    }

    /** All objects with their places, in the order they were given. */
    public List<PlacedObject> placed() {
        return objects.values().stream().map(object -> place(object, world(object.id()))).toList();
    }

    /** The object as a child of another one, or without a parent, but in the same place in the world. */
    public SceneObject moveTo(SceneObject object, long parent) {
        SceneObject moved = object.withParent(parent);
        try {
            return moved.withMatrix(Matrix4f.multiply(Matrix4f.invert(world(parent)), place(object).world()));
        } catch (ArithmeticException e) {
            return moved; // the parent is scaled to nothing: there is no such place
        }
    }
}
