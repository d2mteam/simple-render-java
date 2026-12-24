package com.simplerender.ui.edit;

import com.simplerender.animation.Binding;
import com.simplerender.animation.MeshMotion;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Environment;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The scene as the editor sees it, with the selection and the undo history. Every edit goes
 * through here, so that it can be undone.
 *
 * <p>An edit is any number of changes followed by one {@link #commit}: dragging a slider changes
 * an object many times, but it is one undo step. Changes show up in the scene at once.
 *
 * <p>Only for the JavaFX thread; the engine reads the same (thread-safe) {@link Scene}.
 */
public final class Document {
    private static final int MAX_UNDO_STEPS = 100;
    /** Old versions of large meshes may take a quarter of the memory; it limits the number of steps further. */
    private static final long MAX_UNDO_BYTES = Runtime.getRuntime().maxMemory() / 4;
    private static final Pattern NUMBERED_NAME = Pattern.compile("(.*?) (\\d+)");

    private final Scene scene;
    private final Deque<Edit> undoSteps = new ArrayDeque<>();
    private final Deque<Edit> redoSteps = new ArrayDeque<>();
    private final Set<Long> selection = new LinkedHashSet<>(); // the last one is the active object
    private final List<Runnable> listeners = new ArrayList<>();

    // The edit in progress: the first and the latest version of everything it touched.
    private final Map<Long, Edit.Change> pending = new LinkedHashMap<>();
    private Environment environmentBefore;
    private PostProcessSettings postProcess = new PostProcessSettings();
    private PostProcessSettings postBefore;
    private List<Long> selectionBefore; // null when no edit is in progress

    // For telling whether there are unsaved changes, see state().
    private Object bottomState = new Object(); // what undoing all steps leads back to
    private Object savedState = bottomState;

    public Document(Scene scene) {
        this.scene = scene;
    }

    /** {@code listener} runs after every change of the objects, the environment, the selection or the history. */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public Scene scene() {
        return scene;
    }

    public List<SceneObject> objects() {
        return scene.objects();
    }

    public Optional<SceneObject> find(long id) {
        return scene.find(id);
    }

    /** Which object belongs to which, and where that puts them. */
    public SceneTree tree() {
        return scene.tree();
    }

    // ---- Saving and opening -----------------------------------------------------------------

    /** Everything that a project file keeps. */
    public Project project() {
        return new Project(scene.objects(), scene.environment(), scene.cameraPose(), postProcess);
    }

    /** Stands for how things are after the last step. Undo and redo give earlier values of it again. */
    public Object state() {
        return undoSteps.isEmpty() ? bottomState : undoSteps.peek();
    }

    /** Remembers that the project as it was in {@code state} is in a file, or needs none. */
    public void markSaved(Object state) {
        savedState = state;
        notifyListeners();
    }

    /** From now on, {@link #isModified} until something is saved. */
    public void markUnsaved() {
        savedState = null;
        notifyListeners();
    }

    /** Whether something differs from what was saved last. The camera does not count. */
    public boolean isModified() {
        return state() != savedState || postBefore != null
                || environmentBefore != null && !environmentBefore.equals(scene.environment())
                || pending.values().stream().anyMatch(Edit.Change::changesSomething);
    }

    /** Puts another project in the place of this one. There is nothing to undo, select or save afterwards. */
    public void replaceAll(Project project) {
        selection.clear();
        undoSteps.clear();
        redoSteps.clear();
        pending.clear();
        environmentBefore = null;
        postBefore = null;
        selectionBefore = null;
        scene.objects().forEach(object -> scene.remove(object.id()));
        scene.addAll(project.objects());
        scene.setEnvironment(project.environment());
        scene.setCameraPose(project.camera());
        postProcess = project.postProcess();
        bottomState = new Object();
        savedState = bottomState;
        notifyListeners();
    }

    // ---- Selection --------------------------------------------------------------------------

    /** The selected objects; the active one (the last one selected) is last. */
    public List<SceneObject> selection() {
        return selection.stream().map(scene::find).flatMap(Optional::stream).toList();
    }

    public Optional<SceneObject> active() {
        List<SceneObject> selected = selection();
        return selected.isEmpty() ? Optional.empty() : Optional.of(selected.getLast());
    }

    /** Selects exactly these objects; the last one becomes the active one. */
    public void select(Collection<Long> ids) {
        if (!List.copyOf(selection).equals(List.copyOf(ids))) {
            selection.clear();
            selection.addAll(ids);
            notifyListeners();
        }
    }

    /** Shift-click: adds an object to the selection (as the active one), or removes it if it already was active. */
    public void toggleSelected(long id) {
        boolean wasActive = active().map(SceneObject::id).orElse(-1L) == id;
        selection.remove(id);
        if (!wasActive) {
            selection.add(id);
        }
        notifyListeners();
    }

    // ---- Changes ----------------------------------------------------------------------------

    /** Puts objects at the end of the list, and selects those that belong to none of the others. */
    public void add(List<SceneObject> objects) {
        for (SceneObject object : objects) {
            record(new Edit.Change(scene.objects().size(), null, object));
            scene.add(object);
        }
        select(tree().topmost(objects).stream().map(SceneObject::id).toList());
        notifyListeners();
    }

    /** Copies the selected objects with all that belongs to them, and selects the copies. */
    public void duplicateSelection() {
        SceneTree tree = tree();
        List<SceneObject> copies = new ArrayList<>();
        Map<Long, Long> ids = new HashMap<>(); // from an original to its copy
        Map<Long, Long> models = new HashMap<>(); // parts of one animated model stay together
        for (SceneObject top : tree.topmost(selection())) {
            for (SceneObject original : tree.branch(top)) {
                SceneObject copy = original.duplicate(uniqueName(original.name(), copies));
                copy = copy.withParent(ids.getOrDefault(original.parent(), original.parent()));
                if (copy.content() instanceof ObjectContent.Mesh mesh && mesh.motion() != null) {
                    long number = models.computeIfAbsent(mesh.motion().copy(), old -> MeshMotion.newCopy());
                    copy = copy.withContent(mesh.withMotion(mesh.motion().withCopy(number)));
                }
                ids.put(original.id(), copy.id());
                copies.add(copy);
            }
        }
        add(copies);
    }

    /** Deletes the selected objects with all that belongs to them. Returns how many that were. */
    public int deleteSelection() {
        SceneTree tree = tree();
        List<SceneObject> deleted = tree.topmost(selection()).stream()
                .flatMap(top -> tree.branch(top).stream()).toList();
        for (SceneObject object : deleted) {
            record(new Edit.Change(scene.indexOf(object.id()), object, null));
            scene.remove(object.id());
        }
        select(List.of());
        notifyListeners();
        return deleted.size();
    }

    /**
     * Makes objects belong to another one from now on, or to none ({@link SceneObject#NO_PARENT}). They stay where
     * they are in the world, but meshes that come to an armature follow its bones, and those that leave it get back
     * the shape that they have without. Nothing happens to objects that the new parent belongs to itself.
     */
    public void setParent(List<SceneObject> objects, long parent) {
        SceneTree before = tree();
        List<SceneObject> moved = before.topmost(objects).stream()
                .filter(object -> object.parent() != parent && !before.isInBranch(parent, object)).toList();
        change(moved.stream().map(object -> before.moveTo(object, parent)).toList());

        SceneTree after = tree();
        List<SceneObject> bound = new ArrayList<>();
        for (SceneObject old : moved.stream().flatMap(top -> before.branch(top).stream()).toList()) {
            SceneObject now = scene.find(old.id()).orElseThrow();
            if (!before.armature(old).map(SceneObject::id).equals(after.armature(now).map(SceneObject::id))) {
                bound.add(after.bound(now, Binding.ALL_BONES));
            }
        }
        change(bound);
    }

    /**
     * Puts the selected objects into a new, empty one in the middle of them, and selects it. If they all belong to
     * the same object, the new one does too.
     */
    public void groupSelection() {
        List<SceneObject> tops = tree().topmost(selection());
        if (tops.isEmpty()) {
            return;
        }
        long parent = tops.getFirst().parent();
        boolean together = tops.stream().allMatch(object -> object.parent() == parent);
        Vector3f sum = Vector3f.ZERO;
        for (SceneObject object : tops) {
            sum = sum.add(together ? object.transform().position() : tree().place(object).position());
        }
        SceneObject group = SceneObject.empty(uniqueName("Group", List.of()),
                Transform.IDENTITY.withPosition(sum.scale(1.0f / tops.size())));
        add(List.of(together ? group.withParent(parent) : group));
        setParent(tops, group.id());
    }

    /** Swaps in a new version of an object. Does nothing if the object has been deleted in the meantime. */
    public void change(SceneObject edited) {
        change(List.of(edited));
    }

    /** Like {@link #change(SceneObject)} for several objects; listeners hear about it once. */
    public void change(List<SceneObject> edited) {
        for (SceneObject object : edited) {
            Optional<SceneObject> current = scene.find(object.id());
            if (current.isPresent()) {
                record(new Edit.Change(scene.indexOf(object.id()), current.get(), object));
                scene.replace(object);
            }
        }
        notifyListeners();
    }

    public Environment environment() {
        return scene.environment();
    }

    public void changeEnvironment(Environment edited) {
        startEdit();
        if (environmentBefore == null) {
            environmentBefore = scene.environment();
        }
        scene.setEnvironment(edited);
        notifyListeners();
    }

    /** The render settings. Treat as read-only: change them with {@link #changePostProcess}. */
    public PostProcessSettings postProcess() {
        return postProcess;
    }

    public void changePostProcess(PostProcessSettings edited) {
        startEdit();
        if (postBefore == null) {
            postBefore = postProcess;
        }
        postProcess = edited;
        notifyListeners();
    }

    /**
     * Ends the edit in progress: everything changed since the last commit becomes one undo step.
     *
     * @return whether there is such a step; not if everything is as it was before
     */
    public boolean commit(String name) {
        if (selectionBefore == null) {
            return false;
        }
        List<Edit.Change> changes = pending.values().stream().filter(Edit.Change::changesSomething).toList();
        Environment environmentAfter = scene.environment();
        Environment changedEnvironment = environmentAfter.equals(environmentBefore) ? null : environmentBefore;
        boolean changed = !changes.isEmpty() || changedEnvironment != null || postBefore != null;
        if (changed) {
            undoSteps.push(new Edit(name, changes, changedEnvironment, environmentAfter, postBefore, postProcess,
                    selectionBefore, List.copyOf(selection)));
            forgetOldSteps();
            redoSteps.clear();
        }
        pending.clear();
        environmentBefore = null;
        postBefore = null;
        selectionBefore = null;
        notifyListeners();
        return changed;
    }

    /** The latest step is always kept. */
    private void forgetOldSteps() {
        int steps = 0;
        long bytes = 0;
        boolean forgot = false;
        for (Iterator<Edit> newestFirst = undoSteps.iterator(); newestFirst.hasNext(); ) {
            Edit step = newestFirst.next();
            bytes += step.bytes();
            steps++;
            if (steps > MAX_UNDO_STEPS || steps > 1 && bytes > MAX_UNDO_BYTES) {
                bottomState = forgot ? bottomState : step;
                forgot = true;
                newestFirst.remove();
            }
        }
    }

    // ---- History ----------------------------------------------------------------------------

    /** Name of the step that {@link #undo} would take back. */
    public Optional<String> undoName() {
        return Optional.ofNullable(undoSteps.peek()).map(Edit::name);
    }

    public Optional<String> redoName() {
        return Optional.ofNullable(redoSteps.peek()).map(Edit::name);
    }

    /** Takes back the last step and returns its name, if there was one. */
    public Optional<String> undo() {
        commit("Edit");
        Edit edit = undoSteps.poll();
        if (edit == null) {
            return Optional.empty();
        }
        edit.undo(scene);
        postProcess = edit.postBefore() != null ? edit.postBefore() : postProcess;
        redoSteps.push(edit);
        restoreSelection(edit.selectionBefore());
        return Optional.of(edit.name());
    }

    public Optional<String> redo() {
        commit("Edit");
        Edit edit = redoSteps.poll();
        if (edit == null) {
            return Optional.empty();
        }
        edit.redo(scene);
        postProcess = edit.postBefore() != null ? edit.postAfter() : postProcess;
        undoSteps.push(edit);
        restoreSelection(edit.selectionAfter());
        return Optional.of(edit.name());
    }

    // ---- Helpers ----------------------------------------------------------------------------

    /** {@code wanted}, or with a number added if an object already has that name: "Cube 2", "Cube 3", ... */
    public String uniqueName(String wanted, Collection<SceneObject> alsoTaken) {
        Set<String> taken = new LinkedHashSet<>();
        scene.objects().forEach(object -> taken.add(object.name()));
        alsoTaken.forEach(object -> taken.add(object.name()));
        if (!taken.contains(wanted)) {
            return wanted;
        }
        Matcher numbered = NUMBERED_NAME.matcher(wanted);
        String base = numbered.matches() ? numbered.group(1) : wanted;
        int number = 2;
        while (taken.contains(base + " " + number)) {
            number++;
        }
        return base + " " + number;
    }

    private void record(Edit.Change change) {
        startEdit();
        pending.merge(change.id(), change, Edit.Change::then);
    }

    private void startEdit() {
        if (selectionBefore == null) {
            selectionBefore = List.copyOf(selection);
        }
    }

    private void restoreSelection(List<Long> ids) {
        selection.clear();
        ids.stream().filter(id -> scene.find(id).isPresent()).forEach(selection::add);
        notifyListeners();
    }

    private void notifyListeners() {
        listeners.forEach(Runnable::run);
    }
}
