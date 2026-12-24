package com.simplerender.ui.viewport;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.asset.polygon.Bevel;
import com.simplerender.asset.polygon.Edited;
import com.simplerender.asset.polygon.Inset;
import com.simplerender.asset.polygon.LoopCut;
import com.simplerender.asset.polygon.MeshLoops;
import com.simplerender.asset.polygon.MeshOperations;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.ModifiedMesh;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.spline.Spline;
import com.simplerender.asset.spline.SplineOperations;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.EditOverlay;
import com.simplerender.scene.ElementPicker;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * Edit Mode: changes the shape of one mesh object by its vertices, edges and faces, like Tab in Blender. A curve or
 * patch is changed by its control points instead.
 *
 * <p>The object in the {@link Document} always has the latest shape, so undo works as for any other change. This
 * class follows the document, and remembers for every shape what was selected then. It leaves Edit Mode by itself
 * when the object is hidden, deleted, or no longer the active one.
 */
final class MeshEditor {
    /** With more triangles, the shape could not follow the mouse, and every undo step would need much memory. */
    private static final int MAX_TRIANGLES = ModifiedMesh.MAX_TRIANGLES;

    private final Document document;
    private final StatusBar status;
    private final BooleanSupplier seesThrough;
    /** The shapes that edited meshes have or had, and what was selected of them. */
    private final Map<MeshData, Edited<?>> versions = new WeakHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private SceneObject object; // as it is now; null outside of Edit Mode
    private PlacedObject placed; // the same with its place in the world
    private Shape shape;
    private PolygonMesh mesh; // the parts of the shape that can be selected, see Shape.cage
    private MeshSelection selection = MeshSelection.none(Kind.VERTEX);
    private Vector3f pivot; // null until it is needed

    /** @param seesThrough whether surfaces hide nothing in the picture, see {@link PartTools.View} */
    MeshEditor(Document document, StatusBar status, BooleanSupplier seesThrough) {
        this.document = document;
        this.status = status;
        this.seesThrough = seesThrough;
        document.addListener(this::documentChanged);
    }

    /** {@code listener} runs after Edit Mode was entered or left, and after every change of the shape or selection. */
    void addListener(Runnable listener) {
        listeners.add(listener);
    }

    boolean isActive() {
        return object != null;
    }

    /** The object being edited; only in Edit Mode, like everything below. */
    SceneObject object() {
        return object;
    }

    /** Whether a curve or patch is being edited, which only has points to select. */
    boolean isSpline() {
        return shape instanceof Spline;
    }

    /** Whether it is a curve. */
    boolean isCurve() {
        return shape instanceof Spline spline && spline.isCurve();
    }

    MeshSelection selection() {
        return selection;
    }

    // ---- Entering and leaving ---------------------------------------------------------------

    /** Starts to edit the active object, or stops editing. */
    void toggle() {
        if (isActive()) {
            leave();
            return;
        }
        SceneObject wanted = document.active().orElse(null);
        if (wanted == null || !(wanted.content() instanceof ObjectContent.Mesh content)) {
            status.show("Select a mesh to edit its shape");
            return;
        }
        if (content.motion() != null) {
            status.show(wanted.name() + " is animated: press \"Convert to mesh\" in the Object tab to edit it");
            return;
        }
        int triangles = ModifiedMesh.editedTriangles(content.mesh());
        if (triangles > MAX_TRIANGLES && !(content.mesh().shape() instanceof Spline)) {
            status.show(wanted.name() + " has " + triangles + " triangles; Edit Mode only works with up to "
                    + MAX_TRIANGLES);
        } else if (triangles == 0 || !canEdit(wanted)) {
            status.show(wanted.name() + " cannot be seen, so its shape cannot be edited");
        } else {
            show(wanted);
            mesh.prepare();
            status.show("Editing " + wanted.name());
        }
    }

    private void leave() {
        object = null;
        placed = null;
        shape = null;
        mesh = null;
        document.scene().setEditOverlay(null);
        document.scene().setAtRest(SceneObject.NO_PARENT);
        status.show("Left Edit Mode");
        listeners.forEach(Runnable::run);
    }

    private boolean canEdit(SceneObject object) {
        SceneTree tree = document.tree();
        try {
            Matrix4f.invert(tree.place(object).modelMatrix());
        } catch (ArithmeticException e) {
            return false; // scaled to nothing
        }
        return tree.isShown(object) && object.content() instanceof ObjectContent.Mesh && object.motion() == null;
    }

    private void documentChanged() {
        if (!isActive()) {
            return;
        }
        SceneObject now = document.active().orElse(null);
        if (now == null || now.id() != object.id() || !canEdit(now)) {
            leave();
        } else if (now != object || !Arrays.equals(document.tree().place(now).modelMatrix(), placed.modelMatrix())) {
            show(now);
        }
    }

    /** Edits this version of the object from now on. */
    private void show(SceneObject now) {
        MeshData data = meshOf(now);
        if (object == null || data != meshOf(object)) {
            Edited<?> version = versions.computeIfAbsent(data, this::firstVersion);
            shape = version.shape();
            mesh = shape.cage();
            selection = version.selection();
        }
        object = now;
        placed = document.tree().place(now);
        refresh();
    }

    /**
     * Something that was not made here. If only the settings of a spline or the modifiers of a mesh were changed,
     * what was selected stays selected.
     */
    private Edited<?> firstVersion(MeshData data) {
        if (data.shape() instanceof Spline spline) {
            boolean samePoints = shape instanceof Spline old && old.points().size() == spline.points().size();
            return new Edited<>(spline, samePoints ? selection : MeshSelection.none(Kind.VERTEX));
        }
        Shape made = data.shape() instanceof ModifiedMesh modified ? modified : PolygonMesh.of(data);
        boolean sameCage = mesh != null && made.cage().vertices().equals(mesh.vertices())
                && made.cage().faces().size() == mesh.faces().size();
        return new Edited<>(made, sameCage ? selection : MeshSelection.none(selection.kind()));
    }

    private void refresh() {
        pivot = null;
        document.scene().setAtRest(object.id()); // it has its own shape, which bones may bend
        document.scene().setEditOverlay(new EditOverlay(mesh, selection, isSpline(), placed.modelMatrix()));
        listeners.forEach(Runnable::run);
    }

    private static MeshData meshOf(SceneObject object) {
        return ((ObjectContent.Mesh) object.content()).mesh();
    }

    // ---- Selecting --------------------------------------------------------------------------

    /** Selects whole vertices, edges or faces from now on; what is selected stays selected as far as possible. */
    void selectBy(Kind kind) {
        if (isSpline()) {
            status.show("Curves and patches only have points to select");
        } else {
            select(selection.to(kind, mesh));
        }
    }

    /** Selects everything, or nothing if everything already is. */
    void selectAllOrNone() {
        MeshSelection all = MeshSelection.all(selection.kind(), mesh);
        select(selection.equals(all) ? MeshSelection.none(selection.kind()) : all);
    }

    /** A click: selects what is under the mouse, or nothing. {@code add} keeps the rest and works as a switch. */
    void click(ViewMapping view, double x, double y, boolean add) {
        OptionalInt hit = picker(view, selection.kind()).at(selection.kind(), x, y);
        if (hit.isPresent()) {
            Set<Integer> element = Set.of(hit.getAsInt());
            boolean selected = selection.elements().containsAll(element);
            select(!add ? new MeshSelection(selection.kind(), element)
                    : selected ? selection.without(element) : selection.with(element));
        } else if (!add) {
            select(MeshSelection.none(selection.kind()));
        }
    }

    /** Selects what can be seen in a rectangle, and can add it to the selection or take it away. */
    void box(ViewMapping view, double left, double top, double right, double bottom, boolean add, boolean remove) {
        Set<Integer> elements = picker(view, selection.kind()).in(selection.kind(), left, top, right, bottom);
        select(remove ? selection.without(elements)
                : add ? selection.with(elements) : new MeshSelection(selection.kind(), elements));
    }

    /**
     * Selects the loop through the edge at the mouse: edges or their vertices in line, or a row of faces.
     * {@code add} keeps the rest.
     */
    void selectLoop(ViewMapping view, double x, double y, boolean add) {
        OptionalInt edge = picker(view, Kind.EDGE).at(Kind.EDGE, x, y);
        if (edge.isEmpty()) {
            click(view, x, y, add);
            return;
        }
        Kind kind = selection.kind();
        Set<Integer> loop = kind == Kind.FACE ? MeshLoops.faceLoop(mesh, edge.getAsInt())
                : new MeshSelection(Kind.EDGE, MeshLoops.edgeLoop(mesh, edge.getAsInt())).to(
                        kind == Kind.EDGE ? Kind.EDGE : Kind.VERTEX, mesh).elements();
        select(add ? selection.with(loop) : new MeshSelection(kind, loop));
    }

    /** Adds everything that is connected with the part at the mouse. */
    void selectLinked(ViewMapping view, double x, double y) {
        if (lacksTool()) {
            return;
        }
        Set<Integer> start = new HashSet<>();
        picker(view, Kind.FACE).at(Kind.FACE, x, y)
                .ifPresent(face -> start.add(mesh.faces().get(face).vertices()[0]));
        if (start.isEmpty()) {
            picker(view, Kind.VERTEX).at(Kind.VERTEX, x, y).ifPresent(start::add);
        }
        if (start.isEmpty()) {
            status.show("Point at a part of the mesh to select all that is linked with it");
            return;
        }
        Set<Integer> vertices = MeshLoops.linked(mesh, start.iterator().next());
        select(selection.with(new MeshSelection(Kind.VERTEX, vertices).to(selection.kind(), mesh).elements()));
    }

    /** @param kind what to look for: a click on a face always means the one in front */
    private ElementPicker picker(ViewMapping view, Kind kind) {
        boolean seeThrough = isSpline() || kind != Kind.FACE && seesThrough.getAsBoolean();
        return new ElementPicker(view, document.scene().shownObjects(), placed, mesh, seeThrough,
                shape instanceof ModifiedMesh modified ? modified.reflections() : List.of());
    }

    private void select(MeshSelection wanted) {
        selection = wanted;
        versions.put(meshOf(object), new Edited<>(shape, selection));
        refresh();
    }

    /** The middle of what is selected, in the world; nothing if nothing is. */
    Optional<Vector3f> pivot() {
        if (selection.isEmpty()) {
            return Optional.empty();
        }
        if (pivot == null) {
            pivot = center();
        }
        return Optional.of(pivot);
    }

    /** The middle of what is selected, in the world, or of the whole mesh. */
    Vector3f center() {
        Set<Integer> vertices = selection.vertices(mesh);
        return Matrix4f.transformPoint(placed.modelMatrix(), MeshOperations.average(vertices.isEmpty()
                ? mesh.vertices() : vertices.stream().map(mesh.vertices()::get).toList()));
    }

    // ---- Changes that need no mouse ---------------------------------------------------------

    void delete() {
        if (nothingSelected()) {
            return;
        }
        if (shape instanceof Spline spline) {
            change("Delete points", SplineOperations.delete(spline, selection), spline.isCurve()
                    ? "A curve needs at least two points"
                    : "Select whole rows or columns of points to delete them; two of each have to stay");
            return;
        }
        Edited<PolygonMesh> rest = MeshOperations.delete(mesh, selection);
        change("Delete " + plural(selection.kind()),
                rest.shape().faces().isEmpty() ? Optional.empty() : Optional.of(rest),
                "A mesh needs at least one face. Leave Edit Mode (Tab) to delete the whole object");
    }

    /** Closes a hole in a mesh, joins faces, or connects the ends of a curve, or takes them apart again. */
    void fill() {
        if (shape instanceof Spline spline) {
            Spline other = spline.with(d -> d.closedU = !d.closedU);
            change(spline.closedU() ? "Open curve" : "Close curve", spline.isCurve() && !other.equals(spline)
                    ? Optional.of(new Edited<>(other, selection)) : Optional.empty(), spline.isCurve()
                            ? "A closed curve needs at least three points"
                            : "Closed U and Closed V in the Object tab connect the opposite sides of a patch");
        } else if (!nothingSelected()) {
            change("Fill", MeshOperations.fill(mesh, selection), selection.kind() == Kind.FACE
                    ? "Only connected faces without a hole can be made into one"
                    : "Select the edges around a hole, or at least three vertices that have no face yet");
        }
    }

    /** Puts new points between the selected ones of a curve or patch, or cuts faces of a mesh into smaller ones. */
    void subdivide() {
        if (shape instanceof Spline spline) {
            change("Subdivide", SplineOperations.subdivide(spline, selection),
                    "Select neighbouring points to put new ones between them");
        } else {
            change("Subdivide", MeshOperations.subdivide(mesh, selection), "Select faces to subdivide them");
        }
    }

    /** Makes one vertex of the selected ones. */
    void merge() {
        if (!lacksTool()) {
            change("Merge", MeshOperations.mergeVertices(mesh, selection),
                    "Select two or more vertices to merge them; at least one face has to stay");
        }
    }

    /** Curves and patches do not have all the tools of meshes; says so. */
    private boolean lacksTool() {
        if (isSpline()) {
            status.show("Curves and patches do not have this tool");
        }
        return isSpline();
    }

    /** Changes the shading of the selected faces, or without any, of all of them. */
    void shade(boolean smooth) {
        if (shape instanceof ModifiedMesh modified && modified.subdivision() > 0) {
            status.show("A subdivided mesh is always smooth. Set Subdivision to 0 in the Object tab to shade it");
            return;
        }
        Set<Integer> faces = selection.faces(mesh);
        if (faces.isEmpty()) {
            faces = MeshSelection.all(Kind.FACE, mesh).elements();
        }
        change(smooth ? "Shade smooth" : "Shade flat",
                Optional.of(new Edited<>(MeshOperations.shade(mesh, faces, smooth), selection)), "");
    }

    /** One undo step, or if there is no result, only a message that says why. */
    private void change(String name, Optional<? extends Edited<?>> result, String whyNot) {
        if (result.isPresent()) {
            document.change(withShape(object, result.get(), null));
            document.commit(name);
        }
        status.show(result.isPresent() ? name : whyNot);
    }

    /**
     * An object with another shape. {@link #documentChanged} takes over the selection once it is in the document.
     *
     * @param key see {@link MeshData#key}
     */
    private SceneObject withShape(SceneObject original, Edited<?> edited, Object key) {
        Edited<?> version = keepingModifiers(original, edited);
        MeshData data = version.shape().toMeshData().withKey(key);
        versions.put(data, version);
        return original.withContent(((ObjectContent.Mesh) original.content()).withMesh(data));
    }

    /** The tools work on polygons; the modifiers of a mesh stay on top of what they make. */
    private static Edited<?> keepingModifiers(SceneObject original, Edited<?> edited) {
        return meshOf(original).shape() instanceof ModifiedMesh modified
                && edited.shape() instanceof PolygonMesh polygons
                ? new Edited<>(modified.withBase(polygons), edited.selection()) : edited;
    }

    // ---- Changes that go on with the mouse --------------------------------------------------

    /** What is selected, to move, rotate or scale it. */
    Optional<MeshTarget> grab() {
        return nothingSelected() ? Optional.empty() : Optional.of(target(object));
    }

    /** Extrudes the selection, which then has to be moved. */
    Optional<MeshTarget> extrude() {
        SceneObject before = object;
        Optional<? extends Edited<?>> result = shape instanceof Spline spline
                ? SplineOperations.extrude(spline, selection) : MeshOperations.extrude(mesh, selection);
        if (result.isEmpty()) {
            status.show(!isSpline() ? "Select faces or edges to extrude them"
                    : isCurve() ? "Select the first or the last point of an open curve to make it longer"
                            : "Select points on one open side of the patch to make it larger");
            return Optional.empty();
        }
        document.change(withShape(object, result.get(), null));
        return Optional.of(target(before));
    }

    /** The selected faces, to make an inset of any width. */
    Optional<MeshTarget> inset() {
        if (isSpline() || Inset.of(mesh, selection).isEmpty()) {
            status.show("Select faces to inset them");
            return Optional.empty();
        }
        return grab();
    }

    /** Copies the selected faces, which then have to be moved. */
    Optional<MeshTarget> duplicate() {
        if (lacksTool()) {
            return Optional.empty();
        }
        SceneObject before = object;
        Optional<Edited<PolygonMesh>> result = MeshOperations.duplicate(mesh, selection);
        if (result.isEmpty()) {
            status.show("Select faces to duplicate them");
            return Optional.empty();
        }
        document.change(withShape(object, result.get(), null));
        return Optional.of(target(before));
    }

    /** The selected edges, to bevel them by any width. */
    Optional<MeshTarget> bevel() {
        if (lacksTool()) {
            return Optional.empty();
        }
        if (Bevel.of(mesh, selection).isEmpty()) {
            status.show("Select edges between two faces to bevel them");
            return Optional.empty();
        }
        return grab();
    }

    /**
     * The edge at the mouse, or else the one selected edge, to cut across the faces from there.
     *
     * @param view where to look for the edge, or {@code null} if the mouse is not at one
     */
    Optional<MeshTarget> loopCut(ViewMapping view, double x, double y) {
        if (lacksTool()) {
            return Optional.empty();
        }
        OptionalInt edge = view == null ? OptionalInt.empty() : picker(view, Kind.EDGE).at(Kind.EDGE, x, y);
        Set<Integer> selected = selection.edges(mesh);
        if (edge.isEmpty() && selected.size() == 1) {
            edge = OptionalInt.of(selected.iterator().next());
        }
        if (edge.isEmpty() || LoopCut.of(mesh, edge.getAsInt()).isEmpty()) {
            status.show("Point at an edge of a four-sided face, or select one, to cut a loop across it");
            return Optional.empty();
        }
        SceneObject original = object;
        Kind kind = selection.kind();
        Object key = new Object();
        return Optional.of(new MeshTarget(original, placed.modelMatrix(), shape,
                new MeshSelection(Kind.EDGE, Set.of(edge.getAsInt())),
                cut -> withShape(original, kind != Kind.VERTEX ? cut
                        : new Edited<>(cut.shape(), cut.selection().to(kind, (PolygonMesh) cut.shape())), key)));
    }

    /**
     * The present selection. It can still be moved after Edit Mode has ended, for example because a model that was
     * being opened has been added and selected.
     *
     * @param original what to go back to if the change is cancelled
     */
    private MeshTarget target(SceneObject original) {
        Object key = new Object(); // of all versions while the mouse moves
        return new MeshTarget(original, placed.modelMatrix(), shape, selection,
                edited -> withShape(original, edited, key));
    }

    // ---- Texts ------------------------------------------------------------------------------

    private boolean nothingSelected() {
        if (selection.isEmpty()) {
            status.show("No " + plural(selection.kind()) + " are selected");
        }
        return selection.isEmpty();
    }

    /** What is selected, for the user: "3 of 8 vertices". */
    String describeSelection() {
        return selection.elements().size() + " of " + MeshSelection.count(selection.kind(), mesh) + " "
                + plural(selection.kind());
    }

    private String plural(Kind kind) {
        return switch (kind) {
            case VERTEX -> isSpline() ? "points" : "vertices";
            case EDGE -> "edges";
            case FACE -> "faces";
        };
    }
}
