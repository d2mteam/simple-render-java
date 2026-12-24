package com.simplerender.ui.edit;

import com.simplerender.animation.MeshMotion;
import com.simplerender.asset.MeshData;
import com.simplerender.scene.Environment;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import java.util.List;

/**
 * One undo step: the objects, the environment and the render settings before and after. Objects
 * are immutable, so keeping both versions is all it takes.
 *
 * @param objects           in the order they were changed
 * @param environmentBefore {@code null} if the step did not change the environment
 * @param postBefore        {@code null} if the step did not change the render settings
 */
record Edit(String name, List<Change> objects, Environment environmentBefore, Environment environmentAfter,
        PostProcessSettings postBefore, PostProcessSettings postAfter,
        List<Long> selectionBefore, List<Long> selectionAfter) {

    /**
     * One object before and after the step; {@code null} means it did not exist.
     *
     * @param index its place in the list when it was added or removed
     */
    record Change(int index, SceneObject before, SceneObject after) {
        long id() {
            return (before != null ? before : after).id();
        }

        /** The same object changed again later in the same step. */
        Change then(Change next) {
            return new Change(next.after == null ? next.index : index, before, next.after);
        }

        boolean changesSomething() {
            return before == null ? after != null : !before.equals(after);
        }

        /** Memory for the mesh and the motion that the object had before, as far as it does not have them now. */
        long bytes() {
            MeshData old = mesh(before);
            long bytes = old == null || old == mesh(after) ? 0L : old.bytes();
            MeshMotion motion = before == null ? null : before.motion();
            return motion == null ? bytes : bytes + motion.bytesBeside(after == null ? null : after.motion());
        }

        private static MeshData mesh(SceneObject object) {
            return object != null && object.content() instanceof ObjectContent.Mesh content ? content.mesh() : null;
        }
    }

    /** Roughly how much memory is only needed to be able to undo this step. */
    long bytes() {
        return objects.stream().mapToLong(Change::bytes).sum();
    }

    void redo(Scene scene) {
        for (Change change : objects) {
            put(scene, change.index(), change.before(), change.after());
        }
        if (environmentBefore != null) {
            scene.setEnvironment(environmentAfter);
        }
    }

    void undo(Scene scene) {
        for (Change change : objects.reversed()) {
            put(scene, change.index(), change.after(), change.before());
        }
        if (environmentBefore != null) {
            scene.setEnvironment(environmentBefore);
        }
    }

    private static void put(Scene scene, int index, SceneObject from, SceneObject to) {
        if (to == null) {
            scene.remove(from.id());
        } else if (from == null) {
            scene.insert(index, to);
        } else {
            scene.replace(to);
        }
    }
}
