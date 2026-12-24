package com.simplerender.animation;

import com.simplerender.animation.Armature.Joint;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** The tools that add and remove bones. A bone counts as selected if the joints at both of its ends are. */
public final class ArmatureOperations {

    /** What a tool makes, with the joints that are selected afterwards. */
    public record Edited(Armature armature, Set<Joint> selection) {
    }

    private ArmatureOperations() {
    }

    public static List<Bone> selectedBones(Armature armature, Set<Joint> selection) {
        return armature.bones().stream().filter(bone -> selection.contains(armature.headOf(bone))
                && selection.contains(Armature.tailOf(bone))).toList();
    }

    /**
     * Lets a new bone grow out of every selected joint, except where a selected bone begins. It has no length yet:
     * its tail is selected and has to be moved.
     */
    public static Optional<Edited> extrude(Armature armature, Set<Joint> selection) {
        Set<Joint> starts = armature.joints();
        starts.retainAll(selection);
        selectedBones(armature, selection).forEach(bone -> starts.remove(armature.headOf(bone)));
        List<Bone> bones = new ArrayList<>(armature.bones());
        Set<Joint> tails = new HashSet<>();
        for (Joint joint : starts) {
            Bone from = armature.find(joint.bone()).orElseThrow();
            Vector3f place = armature.place(joint);
            boolean besides = !joint.tail() && from.parent() != Bone.NO_PARENT;
            Bone bone = new Bone(nextId(bones), besides ? from.parent() : from.id(), uniqueName(from.name(), bones),
                    place, place, Transform.IDENTITY);
            bones.add(bone);
            tails.add(Armature.tailOf(bone));
        }
        return tails.isEmpty() ? Optional.empty() : Optional.of(new Edited(new Armature(bones), tails));
    }

    /**
     * Deletes the selected bones, or if there are only single joints, the bones that end there. What they took along
     * belongs to their parents from then on. Nothing is returned if no bone would be left or deleted.
     */
    public static Optional<Edited> delete(Armature armature, Set<Joint> selection) {
        Set<Integer> deleted = selectedBones(armature, selection).stream().map(Bone::id).collect(Collectors.toSet());
        if (deleted.isEmpty()) {
            selection.stream().filter(Joint::tail).forEach(joint -> deleted.add(joint.bone()));
        }
        List<Bone> bones = new ArrayList<>();
        for (Bone bone : armature.bones()) {
            if (!deleted.contains(bone.id())) {
                int parent = bone.parent();
                while (deleted.contains(parent)) {
                    parent = armature.find(parent).orElseThrow().parent();
                }
                bones.add(bone.withParent(parent));
            }
        }
        return deleted.isEmpty() || bones.isEmpty() ? Optional.empty()
                : Optional.of(new Edited(new Armature(bones), Set.of()));
    }

    /** Cuts the selected bones in the middle. */
    public static Optional<Edited> subdivide(Armature armature, Set<Joint> selection) {
        Set<Bone> selected = new HashSet<>(selectedBones(armature, selection));
        List<Bone> bones = new ArrayList<>();
        Map<Integer, Integer> ends = new HashMap<>(); // from a bone that was cut to its second half
        Set<Joint> joints = new HashSet<>(selection);
        for (Bone bone : armature.bones()) {
            Bone moved = bone.withParent(ends.getOrDefault(bone.parent(), bone.parent()));
            if (!selected.contains(bone)) {
                bones.add(moved);
                continue;
            }
            Vector3f middle = bone.head().add(bone.tail()).scale(0.5f);
            bones.add(moved.withEnds(bone.head(), middle));
            List<Bone> all = new ArrayList<>(armature.bones());
            all.addAll(bones);
            Bone half = new Bone(nextId(all), bone.id(), uniqueName(bone.name(), all), middle, bone.tail(),
                    Transform.IDENTITY);
            bones.add(half);
            ends.put(bone.id(), half.id());
            joints.add(Armature.tailOf(half));
        }
        return selected.isEmpty() ? Optional.empty() : Optional.of(new Edited(new Armature(bones), joints));
    }

    /**
     * Makes the mirror images of the selected bones on the other side of x = 0. The names tell the sides apart, as
     * in Blender: "Arm.L" and "Arm.R". An image that is already there is put in its place again; if it is selected
     * too, the one that comes first of the two stays as it is.
     */
    public static Optional<Edited> mirror(Armature armature, Set<Joint> selection) {
        List<Bone> bones = new ArrayList<>(armature.bones());
        Map<Integer, Integer> images = new HashMap<>(); // from a bone to its mirror image
        for (Bone selected : selectedBones(armature, selection)) {
            float x = selected.head().x() + selected.tail().x();
            boolean inTheMiddle = Math.abs(x) <= 1e-4f * selected.head().subtract(selected.tail()).length();
            if (inTheMiddle || images.containsValue(selected.id())) {
                continue;
            }
            Bone bone = !sideOf(selected.name()).isEmpty() ? selected
                    : selected.withName(uniqueName(selected.name() + (x > 0 ? ".L" : ".R"), bones));
            bones.replaceAll(b -> b.id() == bone.id() ? bone : b);
            String other = withoutSide(bone.name()) + (sideOf(bone.name()).equals(".L") ? ".R" : ".L");
            int parent = images.getOrDefault(bone.parent(), bone.parent());
            Optional<Bone> known = bones.stream().filter(b -> b.name().equals(other)).findFirst();
            Bone image = known.orElseGet(() -> new Bone(nextId(bones), parent, other, Vector3f.ZERO, Vector3f.ZERO,
                    Transform.IDENTITY)).withEnds(mirrored(bone.head()), mirrored(bone.tail()));
            if (known.isPresent()) {
                bones.replaceAll(b -> b.id() == image.id() ? image : b);
            } else {
                bones.add(image);
            }
            images.put(bone.id(), image.id());
        }
        if (images.isEmpty()) {
            return Optional.empty();
        }
        Armature result = new Armature(bones);
        Set<Joint> joints = new HashSet<>();
        for (int image : images.values()) {
            Bone bone = result.find(image).orElseThrow();
            joints.add(result.headOf(bone));
            joints.add(Armature.tailOf(bone));
        }
        return Optional.of(new Edited(result, joints));
    }

    private static Vector3f mirrored(Vector3f place) {
        return new Vector3f(-place.x(), place.y(), place.z());
    }

    private static int nextId(List<Bone> bones) {
        return bones.stream().mapToInt(Bone::id).max().orElse(-1) + 1;
    }

    /** The end of a name that tells which side of the body a bone is on, or nothing. */
    private static String sideOf(String name) {
        return name.endsWith(".L") || name.endsWith(".R") ? name.substring(name.length() - 2) : "";
    }

    private static String withoutSide(String name) {
        return name.substring(0, name.length() - sideOf(name).length());
    }

    /** Counts up from a name that is taken: "Arm.L", "Arm 2.L", "Arm 3.L". */
    private static String uniqueName(String wanted, List<Bone> bones) {
        Set<String> taken = bones.stream().map(Bone::name).collect(Collectors.toSet());
        String base = withoutSide(wanted).replaceFirst(" \\d+$", "");
        String name = wanted;
        for (int number = 2; taken.contains(name); number++) {
            name = base + " " + number + sideOf(wanted);
        }
        return name;
    }
}
