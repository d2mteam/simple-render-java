package com.simplerender.ui.viewport;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Armature.Joint;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.util.Set;
import java.util.function.UnaryOperator;

/** Joints of an armature, moved in Edit Mode. The bones between them and the others get longer or shorter. */
final class JointTarget extends PointTarget {
    private final Armature armature;
    private final Set<Joint> joints;

    /**
     * @param original the object to go back to; for bones that have just been extruded, still without them
     * @param toWorld  matrix from the space of the armature to the world
     * @param armature what to start from
     * @param joints   what is moved, not empty
     */
    JointTarget(SceneObject original, float[] toWorld, Armature armature, Set<Joint> joints) {
        super(original, toWorld, center(armature, joints));
        this.armature = armature;
        this.joints = joints;
    }

    /** The middle of some joints of an armature that rests. */
    static Vector3f center(Armature armature, Set<Joint> joints) {
        return joints.stream().map(armature::place).reduce(Vector3f.ZERO, Vector3f::add).scale(1.0f / joints.size());
    }

    @Override
    protected SceneObject changed(UnaryOperator<Vector3f> change) {
        return originals().getFirst().withContent(new ObjectContent.Bones(armature.withJoints(joints, change)));
    }
}
