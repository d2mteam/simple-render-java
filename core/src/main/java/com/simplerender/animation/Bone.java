package com.simplerender.animation;

import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;

/**
 * One bone of an {@link Armature}: a line that turns around its head and takes other bones along. Immutable.
 *
 * @param id     different from all other bones of the armature, and always the same
 * @param parent the id of the bone that takes this one along, or {@link #NO_PARENT}
 * @param head   where it begins at rest, in the space of the armature
 * @param tail   where it ends at rest
 * @param pose   how it is moved, turned and stretched from there, around its head and along the axes of the armature
 */
public record Bone(int id, int parent, String name, Vector3f head, Vector3f tail, Transform pose) {
    public static final int NO_PARENT = -1;

    public Bone withParent(int parent) {
        return new Bone(id, parent, name, head, tail, pose);
    }

    public Bone withName(String name) {
        return new Bone(id, parent, name, head, tail, pose);
    }

    /** At another place while it rests. */
    public Bone withEnds(Vector3f head, Vector3f tail) {
        return new Bone(id, parent, name, head, tail, pose);
    }

    public Bone withPose(Transform pose) {
        return new Bone(id, parent, name, head, tail, pose);
    }
}
