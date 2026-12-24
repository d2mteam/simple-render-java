package com.simplerender.animation;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Bones that bend the meshes which are bound to them, see {@link Binding}. Immutable.
 *
 * <p>A bone is connected to its parent if it begins where that ends; both ends are then one {@link Joint}, so they
 * stay together when it is moved. {@link ArmatureOperations} adds and removes bones.
 *
 * @param bones parents come before their children
 */
public record Armature(List<Bone> bones) {

    /** An end of a bone: what is moved to change the shape of an armature. */
    public record Joint(int bone, boolean tail) {
    }

    public Armature {
        bones = List.copyOf(bones);
        Set<Integer> before = new HashSet<>(Set.of(Bone.NO_PARENT));
        for (Bone bone : bones) {
            if (!before.contains(bone.parent()) || !before.add(bone.id())) {
                throw new IllegalArgumentException("Bone " + bone.name() + " comes before its parent, or twice");
            }
        }
    }

    public Optional<Bone> find(int id) {
        return bones.stream().filter(bone -> bone.id() == id).findFirst();
    }

    /** The bones with these ids, without those that hang, directly or not, on another one of them. */
    public List<Bone> topmost(Set<Integer> ids) {
        return bones.stream().filter(bone -> {
            Optional<Bone> above = find(bone.parent());
            while (above.isPresent() && !ids.contains(above.get().id())) {
                above = find(above.get().parent());
            }
            return ids.contains(bone.id()) && above.isEmpty();
        }).toList();
    }

    // ---- Joints -----------------------------------------------------------------------------

    /** Whether a bone begins where its parent ends. */
    public boolean isConnected(Bone bone) {
        return find(bone.parent()).filter(parent -> parent.tail().equals(bone.head())).isPresent();
    }

    /** The joint at the head of a bone; if it is connected, the one at the tail of its parent. */
    public Joint headOf(Bone bone) {
        return isConnected(bone) ? new Joint(bone.parent(), true) : new Joint(bone.id(), false);
    }

    public static Joint tailOf(Bone bone) {
        return new Joint(bone.id(), true);
    }

    /** All joints, each once. */
    public Set<Joint> joints() {
        Set<Joint> joints = new LinkedHashSet<>();
        for (Bone bone : bones) {
            joints.add(headOf(bone));
            joints.add(tailOf(bone));
        }
        return joints;
    }

    /** Where a joint of this armature is at rest. */
    public Vector3f place(Joint joint) {
        Bone bone = find(joint.bone()).orElseThrow();
        return joint.tail() ? bone.tail() : bone.head();
    }

    /** With some joints at other places. */
    public Armature withJoints(Set<Joint> moved, UnaryOperator<Vector3f> change) {
        return new Armature(bones.stream().map(bone -> bone.withEnds(
                moved.contains(headOf(bone)) ? change.apply(bone.head()) : bone.head(),
                moved.contains(tailOf(bone)) ? change.apply(bone.tail()) : bone.tail())).toList());
    }

    /** With another version of one bone. */
    public Armature with(Bone changed) {
        return new Armature(bones.stream().map(bone -> bone.id() == changed.id() ? changed : bone).toList());
    }

    // ---- Pose -------------------------------------------------------------------------------

    public boolean isPosed() {
        return bones.stream().anyMatch(bone -> !bone.pose().equals(Transform.IDENTITY));
    }

    /**
     * What the pose does to each bone and to everything around it: matrices that take places at rest to where they
     * are in the pose, both in the space of the armature.
     */
    public float[][] moves() {
        float[][] moves = new float[bones.size()][];
        Map<Integer, float[]> byId = new HashMap<>(Map.of(Bone.NO_PARENT, Matrix4f.identity()));
        for (int i = 0; i < moves.length; i++) {
            Bone bone = bones.get(i);
            moves[i] = Matrix4f.multiply(frame(bone, byId.get(bone.parent())), aroundHead(bone));
            byId.put(bone.id(), moves[i]);
        }
        return moves;
    }

    /**
     * The space in which the pose of a bone is meant: its origin is the head, and it moves with the parent.
     *
     * @param parentMove the matrix of the parent from {@link #moves}, or the identity
     */
    public static float[] frame(Bone bone, float[] parentMove) {
        return Matrix4f.multiply(parentMove, Transform.IDENTITY.withPosition(bone.head()).matrix());
    }

    private static float[] aroundHead(Bone bone) {
        return Matrix4f.multiply(bone.pose().matrix(),
                Transform.IDENTITY.withPosition(bone.head().scale(-1)).matrix());
    }

    /** Whether the bones are the same apart from their names, parents and poses. */
    boolean hasSameRest(Armature other) {
        if (bones.size() != other.bones.size()) {
            return false;
        }
        for (int i = 0; i < bones.size(); i++) {
            Bone a = bones.get(i);
            Bone b = other.bones.get(i);
            if (a.id() != b.id() || !a.head().equals(b.head()) || !a.tail().equals(b.tail())) {
                return false;
            }
        }
        return true;
    }
}
