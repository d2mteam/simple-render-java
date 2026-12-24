package com.simplerender.animation;

import com.simplerender.animation.Armature.Joint;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Armatures to start with. */
public final class PrimitiveArmatures {
    private PrimitiveArmatures() {
    }

    /** One bone that stands upright. */
    public static Armature single() {
        return new Armature(List.of(bone(0, Bone.NO_PARENT, "Bone", Vector3f.ZERO, new Vector3f(0, 1, 0))));
    }

    /**
     * The skeleton of a person of 1.76 units who stands on the floor, looks along +Z and holds out both arms. Its
     * joints have to be moved to where those of the mesh are.
     */
    public static Armature human() {
        List<Bone> bones = new ArrayList<>();
        chain(bones, Bone.NO_PARENT, new Vector3f(0, 0.97f, 0),
                List.of("Hips", "Spine", "Chest", "Neck", "Head"),
                new Vector3f(0, 1.07f, 0), new Vector3f(0, 1.24f, 0), new Vector3f(0, 1.44f, 0),
                new Vector3f(0, 1.54f, 0), new Vector3f(0, 1.76f, 0));
        int middle = bones.size();
        chain(bones, 2, new Vector3f(0.02f, 1.4f, 0),
                List.of("Shoulder.L", "Upper arm.L", "Lower arm.L", "Hand.L"),
                new Vector3f(0.16f, 1.42f, 0), new Vector3f(0.44f, 1.42f, 0), new Vector3f(0.7f, 1.42f, 0),
                new Vector3f(0.88f, 1.42f, 0));
        chain(bones, 0, new Vector3f(0.09f, 0.95f, 0),
                List.of("Upper leg.L", "Lower leg.L", "Foot.L"),
                new Vector3f(0.09f, 0.5f, 0.01f), new Vector3f(0.09f, 0.09f, -0.01f),
                new Vector3f(0.09f, 0.02f, 0.13f));
        Armature left = new Armature(bones);
        Set<Joint> side = left.bones().stream().skip(middle)
                .flatMap(bone -> List.of(left.headOf(bone), Armature.tailOf(bone)).stream())
                .collect(Collectors.toSet());
        return ArmatureOperations.mirror(left, side).orElseThrow().armature();
    }

    /** Adds bones that begin where the one before them ends. */
    private static void chain(List<Bone> bones, int parent, Vector3f start, List<String> names, Vector3f... ends) {
        for (int i = 0; i < ends.length; i++) {
            bones.add(bone(bones.size(), i == 0 ? parent : bones.size() - 1, names.get(i),
                    i == 0 ? start : ends[i - 1], ends[i]));
        }
    }

    private static Bone bone(int id, int parent, String name, Vector3f head, Vector3f tail) {
        return new Bone(id, parent, name, head, tail, Transform.IDENTITY);
    }
}
