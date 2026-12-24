package com.simplerender.ui.viewport;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Armature.Joint;
import com.simplerender.animation.ArmatureOperations;
import com.simplerender.animation.ArmatureOperations.Edited;
import com.simplerender.animation.Bone;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import javafx.scene.paint.Color;

/**
 * Changes an armature by its parts. In Edit Mode, these are the joints at the ends of the bones, and all is shown at
 * rest; in Pose Mode, they are whole bones, which bend the meshes that follow them.
 *
 * <p>Like {@link MeshEditor}, it follows the {@link Document}, so undo works as for any other change, and it stops by
 * itself when the armature is hidden, deleted, or no longer the active object.
 */
final class BoneEditor {
    private static final Color EDITED = Color.web("#ffa21f");
    private static final Color POSED = Color.web("#4fb9ff");

    private final Document document;
    private final StatusBar status;
    /** What is or was selected of the armatures that Edit Mode has made. */
    private final Map<Armature, Set<Joint>> versions = new WeakHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private EditorMode mode = EditorMode.OBJECT;
    private SceneObject object; // as it is now; null in Object Mode
    private Armature armature;
    private Set<Joint> joints = Set.of(); // selected in Edit Mode
    private Set<Integer> bones = Set.of(); // the ids of those that are selected in Pose Mode

    BoneEditor(Document document, StatusBar status) {
        this.document = document;
        this.status = status;
        document.addListener(this::documentChanged);
    }

    /** {@code listener} runs after the mode, the armature or the selection has changed. */
    void addListener(Runnable listener) {
        listeners.add(listener);
    }

    EditorMode mode() {
        return mode;
    }

    /** The armature; like everything below, only in Edit Mode and Pose Mode. */
    SceneObject object() {
        return object;
    }

    // ---- Changing the mode ------------------------------------------------------------------

    /** Starts Edit Mode or Pose Mode for the active armature, or the one that the active object is in; or stops it. */
    void toggle(EditorMode wanted) {
        if (mode == wanted) {
            leave();
            return;
        }
        SceneTree tree = document.tree();
        Optional<SceneObject> found = document.active().flatMap(active ->
                active.content() instanceof ObjectContent.Bones ? Optional.of(active) : tree.armature(active));
        if (found.isEmpty()) {
            status.show("Select an armature to pose its bones, or a mesh that belongs to one");
        } else if (!canEdit(found.get())) {
            status.show(found.get().name() + " cannot be seen, so its bones cannot be changed");
        } else {
            document.select(List.of(found.get().id()));
            if (mode != EditorMode.OBJECT) {
                takeOverSelection();
            }
            mode = wanted;
            show(found.get());
            if (mode == EditorMode.EDIT && joints.isEmpty() && armature.bones().size() == 1) {
                selectJoints(Set.of(Armature.tailOf(armature.bones().getFirst()))); // a new one, ready to grow
            }
            status.show((mode == EditorMode.POSE ? "Posing " : "Editing the bones of ") + object.name());
        }
    }

    /** What is selected stays selected in the other mode. */
    private void takeOverSelection() {
        if (mode == EditorMode.POSE) {
            joints = new HashSet<>();
            armature.bones().stream().filter(bone -> bones.contains(bone.id())).forEach(bone -> {
                joints.add(armature.headOf(bone));
                joints.add(Armature.tailOf(bone));
            });
            versions.put(armature, joints);
        } else {
            bones = ids(ArmatureOperations.selectedBones(armature, joints));
        }
    }

    private void leave() {
        status.show(mode == EditorMode.POSE ? "Left Pose Mode" : "Left Edit Mode");
        mode = EditorMode.OBJECT;
        object = null;
        document.scene().setAtRest(SceneObject.NO_PARENT);
        listeners.forEach(Runnable::run);
    }

    private boolean canEdit(SceneObject object) {
        SceneTree tree = document.tree();
        try {
            Matrix4f.invert(tree.world(object.id()));
        } catch (ArithmeticException e) {
            return false; // scaled to nothing
        }
        return tree.isShown(object) && object.content() instanceof ObjectContent.Bones;
    }

    private void documentChanged() {
        if (mode == EditorMode.OBJECT) {
            return;
        }
        SceneObject now = document.active().orElse(null);
        if (now == null || now.id() != object.id() || !canEdit(now)) {
            leave();
        } else if (now != object) {
            show(now);
        }
    }

    /** Shows this version of the armature from now on, with what was selected of it, or what still is there. */
    private void show(SceneObject now) {
        object = now;
        armature = ((ObjectContent.Bones) now.content()).armature();
        joints = versions.getOrDefault(armature, common(joints, armature.joints()));
        bones = common(bones, ids(armature.bones()));
        refresh();
    }

    private void refresh() {
        document.scene().setAtRest(mode == EditorMode.EDIT ? object.id() : SceneObject.NO_PARENT);
        listeners.forEach(Runnable::run);
    }

    private static <E> Set<E> common(Set<E> some, Set<E> others) {
        return some.stream().filter(others::contains).collect(Collectors.toSet());
    }

    private static Set<Integer> ids(List<Bone> bones) {
        return bones.stream().map(Bone::id).collect(Collectors.toSet());
    }

    // ---- Selecting --------------------------------------------------------------------------

    /** How the armature is drawn, with what is selected. */
    BoneView.Look look() {
        return mode == EditorMode.POSE ? new BoneView.Look(false, bones, null, POSED)
                : new BoneView.Look(false, ids(ArmatureOperations.selectedBones(armature, joints)), joints, EDITED);
    }

    private BoneView picture(ViewMapping view) {
        return new BoneView(view, placed(), mode == EditorMode.EDIT);
    }

    /** A click: selects what is at the mouse, or nothing. {@code add} keeps the rest and works as a switch. */
    void click(ViewMapping view, double x, double y, boolean add) {
        BoneView picture = picture(view);
        Optional<Bone> bone = picture.boneAt(x, y);
        if (mode == EditorMode.POSE) {
            selectBones(clicked(bones, bone.map(b -> Set.of(b.id())).orElse(Set.of()), add));
        } else {
            selectJoints(clicked(joints, picture.jointAt(x, y).map(Set::of).or(() ->
                    bone.map(b -> Set.of(armature.headOf(b), Armature.tailOf(b)))).orElse(Set.of()), add));
        }
    }

    private static <E> Set<E> clicked(Set<E> selected, Set<E> hit, boolean add) {
        return !add ? hit : combined(selected, hit, !hit.isEmpty() && selected.containsAll(hit));
    }

    private static <E> Set<E> combined(Set<E> selected, Set<E> others, boolean remove) {
        Set<E> result = new HashSet<>(selected);
        if (remove) {
            result.removeAll(others);
        } else {
            result.addAll(others);
        }
        return result;
    }

    /** Selects the joints in a rectangle, or the bones that it touches. */
    void box(ViewMapping view, double left, double top, double right, double bottom, boolean add, boolean remove) {
        BoneView picture = picture(view);
        if (mode == EditorMode.POSE) {
            Set<Integer> hit = ids(picture.bonesIn(left, top, right, bottom));
            selectBones(add || remove ? combined(bones, hit, remove) : hit);
        } else {
            Set<Joint> hit = armature.joints().stream().filter(joint -> picture.place(joint).filter(p ->
                    p.x() >= left && p.x() <= right && p.y() >= top && p.y() <= bottom).isPresent())
                    .collect(Collectors.toSet());
            selectJoints(add || remove ? combined(joints, hit, remove) : hit);
        }
    }

    /** Selects everything, or nothing if everything already is. */
    void selectAllOrNone() {
        if (mode == EditorMode.POSE) {
            Set<Integer> all = ids(armature.bones());
            selectBones(bones.equals(all) ? Set.of() : all);
        } else {
            selectJoints(joints.equals(armature.joints()) ? Set.of() : armature.joints());
        }
    }

    private void selectJoints(Set<Joint> wanted) {
        joints = wanted;
        versions.put(armature, joints);
        refresh();
    }

    private void selectBones(Set<Integer> wanted) {
        bones = wanted;
        refresh();
    }

    /** The only bone that is selected, or the one with the only selected joint. */
    Optional<Bone> single() {
        if (mode == EditorMode.EDIT && joints.size() == 1) {
            return armature.find(joints.iterator().next().bone());
        }
        List<Bone> selected = mode == EditorMode.EDIT ? ArmatureOperations.selectedBones(armature, joints)
                : armature.bones().stream().filter(bone -> bones.contains(bone.id())).toList();
        return selected.size() == 1 ? Optional.of(selected.getFirst()) : Optional.empty();
    }

    /** What is selected, for the user: "3 of 8 joints". */
    String describeSelection() {
        return mode == EditorMode.POSE ? bones.size() + " of " + armature.bones().size() + " bones"
                : joints.size() + " of " + armature.joints().size() + " joints";
    }

    /** The middle of what is selected, in the world; nothing if nothing is. */
    Optional<Vector3f> pivot() {
        return nothingSelected() ? Optional.empty() : Optional.of(center());
    }

    private boolean nothingSelected() {
        return mode == EditorMode.POSE ? bones.isEmpty() : joints.isEmpty();
    }

    /** The middle of what is selected, in the world, or of all. */
    Vector3f center() {
        if (mode == EditorMode.POSE) {
            return new PoseTarget(placed(), bones.isEmpty() ? ids(armature.bones()) : bones,
                    Transformation.Kind.ROTATE).center();
        }
        return Matrix4f.transformPoint(placed().world(),
                JointTarget.center(armature, joints.isEmpty() ? armature.joints() : joints));
    }

    private PlacedObject placed() {
        return document.tree().place(object);
    }

    // ---- Changes that need no mouse ---------------------------------------------------------

    void delete() {
        change("Delete bones", ArmatureOperations.delete(armature, joints), joints.isEmpty()
                ? "No joints are selected"
                : "An armature needs at least one bone. Leave Edit Mode (Tab) to delete the whole object");
    }

    void subdivide() {
        change("Subdivide", ArmatureOperations.subdivide(armature, joints), "Select bones to cut them in the middle");
    }

    void mirror() {
        change("Mirror", ArmatureOperations.mirror(armature, joints),
                "Select bones beside the middle (X = 0) to make the same ones on the other side");
    }

    /** Another name for the {@link #single} bone. */
    void rename(String name) {
        Bone bone = single().orElseThrow();
        boolean taken = armature.bones().stream().anyMatch(b -> b.id() != bone.id() && b.name().equals(name));
        if (!name.isBlank() && !name.equals(bone.name())) {
            change("Rename bone", taken ? Optional.empty()
                    : Optional.of(new Edited(armature.with(bone.withName(name)), joints)),
                    "There is already a bone called " + name);
        }
    }

    /** Takes a part of the pose back, of the selected bones or, without any, of all. */
    void clear(String name, UnaryOperator<Transform> without) {
        Armature result = armature;
        for (Bone bone : armature.bones()) {
            if (bones.isEmpty() || bones.contains(bone.id())) {
                result = result.with(bone.withPose(without.apply(bone.pose())));
            }
        }
        change(name, result.equals(armature) ? Optional.empty() : Optional.of(new Edited(result, joints)),
                "There is nothing to clear");
    }

    /** One undo step, or if there is no result, only a message that says why. */
    private void change(String name, Optional<Edited> result, String whyNot) {
        if (result.isPresent()) {
            put(result.get());
            document.commit(name);
        }
        status.show(result.isPresent() ? name : whyNot);
    }

    /** {@link #documentChanged} takes over the selection. */
    private void put(Edited edited) {
        versions.put(edited.armature(), edited.selection());
        document.change(object.withContent(new ObjectContent.Bones(edited.armature())));
    }

    // ---- Changes that go on with the mouse --------------------------------------------------

    /** What is selected, to move, rotate or scale it. */
    Optional<Transformation.Target> grab(Transformation.Kind kind) {
        if (nothingSelected()) {
            status.show(mode == EditorMode.POSE ? "No bones are selected" : "No joints are selected");
            return Optional.empty();
        }
        return Optional.of(mode == EditorMode.POSE ? new PoseTarget(placed(), bones, kind)
                : new JointTarget(object, placed().world(), armature, joints));
    }

    /** Lets new bones grow out of the selected joints; their ends then have to be moved. */
    Optional<JointTarget> extrude() {
        SceneObject before = object;
        Optional<Edited> result = ArmatureOperations.extrude(armature, joints);
        if (result.isEmpty()) {
            status.show("Select a joint to let a new bone grow out of it");
            return Optional.empty();
        }
        put(result.get());
        return Optional.of(new JointTarget(before, placed().world(), armature, joints));
    }
}
