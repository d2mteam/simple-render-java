package com.simplerender.ui.viewport;

import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.BoundingSphere;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.InputState;
import com.simplerender.scene.Picker;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * The picture of the scene with everything you can do to it: click to select, fly and orbit, and
 * move, rotate or scale the selection with the keyboard. In Edit Mode, the selection is a part of a mesh
 * instead of objects; what is special about that is in {@link MeshEditor}.
 *
 * <p>Mouse and keys are handled on the JavaFX thread. Camera movement is passed on to the engine
 * with {@link #pollInput}; everything else changes the {@link Document}.
 */
public final class Viewport {
    private static final double WHEEL_STEP = 40.0; // scroll units per mouse wheel notch
    private static final double CLICK_RADIUS = 14.0; // pixels around an icon that count as hitting it
    private static final double BOX_START = 5.0; // pixels the mouse has to be dragged to select with a rectangle
    private static final String HINTS_IDLE = "Click: select (Shift adds)   Right button + W A S D Q E: fly   "
            + "Middle button: orbit (Shift: pan)   G move   R rotate   S scale   Shift+D duplicate   "
            + "X delete   F frame   Tab: edit mesh";
    private static final String HINTS_EDIT = "1 2 3: mode  A all  L linked  Alt+click: loop  G R S  "
            + "E extrude  I inset  Ctrl+B bevel  Ctrl+R loop cut  Shift+D copy  M merge  F fill  X delete  Tab: done";
    private static final String HINTS_POINTS = "Click or drag: select (Shift adds, Ctrl+drag removes)   A all   "
            + "G move   R rotate   S scale   E or Ctrl+click: extend   F close   X delete   Tab: done";
    private static final String HINTS_FLYING = "W A S D: fly   E: up   Q: down   Release the right button to stop";
    private static final String HINTS_TRANSFORM = "Move the mouse   X Y Z: limit to an axis   Type a number for an "
            + "exact value   Click or Enter: accept   Right click or Esc: cancel";
    private static final String HINTS_INSET = "Move the mouse to the middle   Type a number for an exact value   "
            + "Click or Enter: accept   Right click or Esc: cancel";

    private static final String HINTS_BEVEL = "Move away from the middle: wider   Wheel: segments   "
            + "Type the width   Click or Enter: accept   Right click or Esc: cancel";
    private static final String HINTS_LOOP_CUT = "Move along the edge: slide   Wheel: cuts   Type the slide   "
            + "Click or Enter: accept   Right click or Esc: cancel";

    private final Document document;
    private final Scene scene;
    private final StatusBar status;
    private final FrameView frames = new FrameView(this::frameShown);
    private final Overlay overlay = new Overlay();
    private final NavigationInput navigation = new NavigationInput();
    private final MeshEditor editor;
    private final EditBar editBar;
    private final ReadOnlyBooleanWrapper editing = new ReadOnlyBooleanWrapper(false);
    private final StackPane root = new StackPane(frames.node(), overlay.node());
    private CameraSnapshot camera; // of the picture on screen
    private Transformation transformation;
    private String transformationName;
    private boolean transformationShown;   // the scene has changed since the last frame came
    private boolean transformationWaiting; // the mouse has moved since then
    private double wheelTurned;            // notches that have not reached the transformation yet
    private Point2D boxStart; // where the left button went down in Edit Mode; null if it is not held
    private double mouseX;
    private double mouseY;

    public Viewport(Document document, StatusBar status) {
        this.document = document;
        this.scene = document.scene();
        this.status = status;
        editor = new MeshEditor(document, status);
        editBar = new EditBar(editor, new EditBar.Starters(this::startExtrude, this::startInset, this::startBevel,
                () -> startLoopCut(false), this::startMeshDuplicate), this::focusView);
        editor.addListener(this::editorChanged);
        StackPane.setAlignment(editBar.node(), Pos.TOP_LEFT);
        StackPane.setMargin(editBar.node(), new Insets(8));
        root.getChildren().add(editBar.node());
        overlay.node().widthProperty().bind(root.widthProperty());
        overlay.node().heightProperty().bind(root.heightProperty());
        root.setFocusTraversable(true);
        root.addEventHandler(MouseEvent.MOUSE_PRESSED, this::mousePressed);
        root.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::mouseDragged);
        root.addEventHandler(MouseEvent.MOUSE_MOVED, this::mouseMoved);
        root.addEventHandler(MouseEvent.MOUSE_RELEASED, this::mouseReleased);
        root.addEventHandler(ScrollEvent.SCROLL, event -> {
            if (transformation == null) {
                navigation.zoom(event.getDeltaY() / WHEEL_STEP);
            } else {
                turnWheel(event.getDeltaY() / WHEEL_STEP);
            }
        });
        showHints();
    }

    public Region node() {
        return root;
    }

    public void focusView() {
        root.requestFocus();
    }

    public boolean isHovered() {
        return root.isHover();
    }

    // ---- Engine side ------------------------------------------------------------------------

    /** Called by the render thread for every frame. */
    public InputState pollInput() {
        return navigation.poll();
    }

    /** Called by the render thread: shows a finished frame. See {@code EngineHost.onFrame}. */
    public void onFrame(ByteBuffer bgraPixels, int width, int height, CameraSnapshot frameCamera) {
        frames.onFrame(bgraPixels, width, height, frameCamera);
    }

    private void frameShown(CameraSnapshot shownCamera) {
        camera = shownCamera;
        transformationShown = false;
        if (transformationWaiting) {
            updateTransformation();
        } else {
            draw();
        }
    }

    private void draw() {
        if (camera != null) {
            Set<Long> selected = new HashSet<>();
            document.selection().forEach(object -> selected.add(object.id()));
            if (editor.isActive()) {
                selected.remove(editor.object().id()); // its edges are drawn instead of a box
            }
            long activeId = document.active().map(SceneObject::id).orElse(-1L);
            overlay.draw(mapping(), scene.shownObjects(), scene.tree(), selected, activeId, transformation);
            selectionBox().ifPresent(overlay::drawSelectionBox);
        }
    }

    private ViewMapping mapping() {
        return new ViewMapping(camera, Math.max(root.getWidth(), 1), Math.max(root.getHeight(), 1));
    }

    // ---- Keyboard ---------------------------------------------------------------------------

    /** The right mouse button is held: W A S D Q E fly the camera. */
    public boolean isFlying() {
        return navigation.isLooking();
    }

    public void flyKey(KeyCode code, boolean pressed) {
        navigation.key(code, pressed);
    }

    /** Forgets held buttons and keys, for example when the window loses focus. */
    public void releaseAll() {
        navigation.releaseAll();
        boxStart = null;
        root.setCursor(Cursor.DEFAULT);
        if (transformation != null) {
            finishTransformation(false);
        }
        showHints();
    }

    public boolean isTransforming() {
        return transformation != null;
    }

    /** Keys while a move, rotation or scaling is going on. Always uses the key up. */
    public void transformKey(KeyEvent event) {
        switch (event.getCode()) {
            case ESCAPE -> finishTransformation(false);
            case ENTER -> finishTransformation(true);
            case X -> toggleAxis(Transformation.Axis.X);
            case Y -> toggleAxis(Transformation.Axis.Y);
            case Z -> toggleAxis(Transformation.Axis.Z);
            case BACK_SPACE -> {
                transformation.backspace();
                updateTransformation();
            }
            default -> {
                transformation.type(event.getText());
                updateTransformation();
            }
        }
    }

    public void startMove() {
        startWithSelection(Transformation.Kind.MOVE);
    }

    public void startRotate() {
        startWithSelection(Transformation.Kind.ROTATE);
    }

    public void startScale() {
        startWithSelection(Transformation.Kind.SCALE);
    }

    /** Copies the selection and moves the copies with the mouse. */
    public void startDuplicate() {
        if (canStart() && !document.selection().isEmpty()) {
            document.duplicateSelection();
            start(Transformation.Kind.MOVE, "Duplicate", ObjectTarget.of(document.tree(), document.selection()), null);
        }
    }

    /** Moves the camera back until the selection (or, with nothing selected, everything) is in view. */
    public void frameSelection() {
        List<SceneObject> objects = document.selection().isEmpty() ? document.objects() : document.selection();
        if (!objects.isEmpty()) {
            frame(BoundingSphere.around(shown(objects)));
        }
    }

    /** Moves the camera back until this part of the world is in view. */
    public void frame(BoundingSphere area) {
        float aspectRatio = (float) (root.getWidth() / Math.max(root.getHeight(), 1));
        scene.frameCamera(area, aspectRatio);
    }

    /** Objects with all that belongs to them, as they are on the screen: animated meshes in their present pose. */
    private List<PlacedObject> shown(List<SceneObject> objects) {
        SceneTree tree = document.tree();
        double time = scene.animationTime();
        return tree.topmost(objects).stream().flatMap(top -> tree.branch(top).stream())
                .map(object -> tree.place(object).shownAt(time)).toList();
    }

    // ---- Edit Mode --------------------------------------------------------------------------

    /** Whether the shape of a mesh is being edited. */
    public ReadOnlyBooleanProperty editingProperty() {
        return editing.getReadOnlyProperty();
    }

    /** Starts to edit the shape of the active object, or stops. */
    public void toggleEditing() {
        if (transformation == null) {
            editor.toggle();
        }
    }

    private void editorChanged() {
        if (editing.get() != editor.isActive()) {
            editing.set(editor.isActive());
            boxStart = null;
            showHints();
        }
        editBar.refresh();
    }

    /** Keys during Edit Mode. Returns whether the key was used. */
    public boolean editKey(KeyEvent event) {
        if (event.isAltDown()) {
            return false;
        }
        if (event.isShortcutDown() || event.isShiftDown()) {
            return editKeyWithModifier(event);
        }
        switch (event.getCode()) {
            case TAB -> toggleEditing();
            case DIGIT1 -> editor.selectBy(MeshSelection.Kind.VERTEX);
            case DIGIT2 -> editor.selectBy(MeshSelection.Kind.EDGE);
            case DIGIT3 -> editor.selectBy(MeshSelection.Kind.FACE);
            case A -> editor.selectAllOrNone();
            case G -> startMove();
            case R -> startRotate();
            case S -> startScale();
            case E -> startExtrude();
            case I -> startInset();
            case F -> editor.fill();
            case X, DELETE -> editor.delete();
            case M -> editor.merge();
            case L -> {
                if (camera != null) {
                    editor.selectLinked(mapping(), mouseX, mouseY);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Ctrl+B, Ctrl+R and Shift+D; other keys with Ctrl or Shift are not Edit Mode's. */
    private boolean editKeyWithModifier(KeyEvent event) {
        KeyCode key = event.getCode();
        if (event.isShortcutDown() && !event.isShiftDown() && key == KeyCode.B) {
            startBevel();
        } else if (event.isShortcutDown() && !event.isShiftDown() && key == KeyCode.R) {
            startLoopCut(true);
        } else if (event.isShiftDown() && !event.isShortcutDown() && key == KeyCode.D) {
            startMeshDuplicate();
        } else {
            return false;
        }
        return true;
    }

    private void startBevel() {
        if (canStart()) {
            editor.bevel().ifPresent(target -> start(Transformation.Kind.BEVEL, "Bevel", target, null));
        }
    }

    /** @param atMouse whether the edge under the mouse counts; not after a click on the button */
    private void startLoopCut(boolean atMouse) {
        if (canStart()) {
            editor.loopCut(atMouse ? mapping() : null, mouseX, mouseY)
                    .ifPresent(target -> start(Transformation.Kind.LOOP_CUT, "Loop cut", target, null));
        }
    }

    private void startMeshDuplicate() {
        if (canStart()) {
            editor.duplicate().ifPresent(target -> start(Transformation.Kind.MOVE, "Duplicate", target, null));
        }
    }

    private void startExtrude() {
        if (canStart()) {
            editor.extrude().ifPresent(target ->
                    start(Transformation.Kind.MOVE, "Extrude", target, target.normal().orElse(null)));
        }
    }

    /** Extrudes the selection straight to the mouse, so that a curve can be drawn with a click for every point. */
    private void extrudeToMouse() {
        editor.extrude().ifPresent(target -> {
            Vector3f place = mapping().pointAtDepthOf(target.center(), mouseX, mouseY);
            document.change(target.moved(place.subtract(target.center())));
            document.commit("Extrude");
            status.show("Extrude");
        });
    }

    private void startInset() {
        if (canStart()) {
            editor.inset().ifPresent(target -> start(Transformation.Kind.INSET, "Inset", target, null));
        }
    }

    /** The rectangle that is being dragged to select something, once it is large enough to be meant as one. */
    private Optional<Rectangle2D> selectionBox() {
        if (boxStart == null || boxStart.distance(mouseX, mouseY) < BOX_START) {
            return Optional.empty();
        }
        return Optional.of(new Rectangle2D(Math.min(boxStart.getX(), mouseX), Math.min(boxStart.getY(), mouseY),
                Math.abs(boxStart.getX() - mouseX), Math.abs(boxStart.getY() - mouseY)));
    }

    private void selectInMesh(MouseEvent event) {
        Optional<Rectangle2D> box = selectionBox();
        boxStart = null;
        if (box.isPresent()) {
            Rectangle2D b = box.get();
            editor.box(mapping(), b.getMinX(), b.getMinY(), b.getMaxX(), b.getMaxY(), event.isShiftDown(),
                    event.isShortcutDown());
        } else if (event.isShortcutDown()) {
            extrudeToMouse();
        } else if ((event.isAltDown() || event.getClickCount() == 2) && !editor.isSpline()) {
            editor.selectLoop(mapping(), mouseX, mouseY, event.isShiftDown());
        } else {
            editor.click(mapping(), mouseX, mouseY, event.isShiftDown());
        }
        draw();
    }

    // ---- Moving, rotating and scaling -------------------------------------------------------

    private boolean canStart() {
        return transformation == null && camera != null && !navigation.isLooking() && boxStart == null;
    }

    private void startWithSelection(Transformation.Kind kind) {
        if (!canStart()) {
            return;
        }
        if (editor.isActive()) {
            editor.grab().ifPresent(target -> start(kind, kind.label(), target, null));
        } else if (!document.selection().isEmpty()) {
            start(kind, kind.label(), ObjectTarget.of(document.tree(), document.selection()), null);
        }
    }

    private void start(Transformation.Kind kind, String name, Transformation.Target target,
            Transformation.Axis axis) {
        transformation = new Transformation(kind, target, axis, mapping(), mouseX, mouseY);
        transformationName = name;
        editBar.node().setMouseTransparent(true); // a click on it accepts, as everywhere
        wheelTurned = 0.0;
        status.showHints(switch (kind) {
            case INSET -> HINTS_INSET;
            case BEVEL -> HINTS_BEVEL;
            case LOOP_CUT -> HINTS_LOOP_CUT;
            case MOVE, ROTATE, SCALE -> HINTS_TRANSFORM;
        });
        updateTransformation();
    }

    /** A touchpad turns the wheel in small parts of a notch, which add up. */
    private void turnWheel(double notches) {
        wheelTurned += notches;
        int whole = (int) wheelTurned;
        wheelTurned -= whole;
        if (whole != 0 && transformation.wheel(whole)) {
            updateWhenShown();
        }
    }

    private void toggleAxis(Transformation.Axis axis) {
        transformation.toggleAxis(axis);
        updateTransformation();
    }

    /** Shows the result of the transformation as it is now. */
    private void updateTransformation() {
        document.change(transformation.result());
        transformationShown = true;
        transformationWaiting = false;
        status.show(transformation.describe());
        draw();
    }

    private void finishTransformation(boolean accept) {
        if (!accept || transformation.changesNothing()) {
            document.change(transformation.originals());
        } else if (transformationWaiting) {
            document.change(transformation.result());
        }
        boolean changed = document.commit(transformationName);
        status.show(changed ? transformationName : transformationName + " cancelled");
        transformation = null;
        transformationWaiting = false;
        editBar.node().setMouseTransparent(false);
        showHints();
        draw();
    }

    // ---- Mouse ------------------------------------------------------------------------------

    private void mousePressed(MouseEvent event) {
        root.requestFocus();
        remember(event);
        if (transformation != null) {
            finishTransformation(event.getButton() == MouseButton.PRIMARY);
            return;
        }
        boxStart = null; // another button takes over
        switch (event.getButton()) {
            case PRIMARY -> {
                if (!editor.isActive()) {
                    select(event.isShiftDown());
                } else if (camera != null) {
                    boxStart = new Point2D(mouseX, mouseY); // a click or a rectangle: the release tells
                }
            }
            case SECONDARY -> {
                navigation.setLooking(true);
                root.setCursor(Cursor.NONE);
                status.showHints(HINTS_FLYING);
            }
            case MIDDLE -> document.active().ifPresent(object -> scene.setCameraPivot(editor.isActive()
                    ? editor.center() : BoundingSphere.around(shown(document.selection())).center()));
            default -> { }
        }
    }

    private void mouseDragged(MouseEvent event) {
        double dx = event.getX() - mouseX;
        double dy = event.getY() - mouseY;
        remember(event);
        if (transformation != null) {
            updateTransformationFromMouse();
        } else if (boxStart != null) {
            draw();
        } else if (event.getButton() == MouseButton.SECONDARY) {
            navigation.look(dx, dy);
        } else if (event.getButton() == MouseButton.MIDDLE && event.isShiftDown()) {
            navigation.pan(dx / Math.max(root.getHeight(), 1), dy / Math.max(root.getHeight(), 1));
        } else if (event.getButton() == MouseButton.MIDDLE) {
            navigation.orbit(dx, dy);
        }
    }

    private void mouseMoved(MouseEvent event) {
        remember(event);
        if (transformation != null) {
            updateTransformationFromMouse();
        }
    }

    private void mouseReleased(MouseEvent event) {
        remember(event);
        if (event.getButton() == MouseButton.PRIMARY && boxStart != null) {
            selectInMesh(event);
        } else if (event.getButton() == MouseButton.SECONDARY) {
            navigation.setLooking(false);
            root.setCursor(Cursor.DEFAULT);
            showHints();
        }
    }

    private void remember(MouseEvent event) {
        mouseX = event.getX();
        mouseY = event.getY();
    }

    /** At most once per frame: the mouse may report more often, and changing a large mesh takes a while. */
    private void updateTransformationFromMouse() {
        transformation.mouseTo(mouseX, mouseY);
        updateWhenShown();
    }

    private void updateWhenShown() {
        if (transformationShown) {
            transformationWaiting = true;
        } else {
            updateTransformation();
        }
    }

    private void showHints() {
        status.showHints(!editor.isActive() ? HINTS_IDLE : editor.isSpline() ? HINTS_POINTS : HINTS_EDIT);
    }

    // ---- Selecting --------------------------------------------------------------------------

    /** Selects what is under the mouse: a mesh, or the icon of something else. Nothing deselects. */
    private void select(boolean add) {
        if (camera == null) {
            return;
        }
        ViewMapping view = mapping();
        Ray ray = view.rayThrough(mouseX, mouseY);
        List<PlacedObject> objects = scene.shownObjects();
        Optional<Picker.Hit> mesh = Picker.pick(ray, objects);
        float meshDistance = mesh.map(Picker.Hit::distance).orElse(Float.POSITIVE_INFINITY);
        SceneObject hit = iconAt(view, ray, meshDistance, objects).orElse(mesh.map(Picker.Hit::object).orElse(null));
        if (hit == null) {
            if (!add) {
                document.select(List.of());
            }
        } else if (add) {
            document.toggleSelected(hit.id());
        } else {
            document.select(List.of(hit.id()));
        }
    }

    /** The object whose icon is closest to the mouse and not behind a mesh. */
    private Optional<SceneObject> iconAt(ViewMapping view, Ray ray, float meshDistance, List<PlacedObject> objects) {
        SceneObject nearest = null;
        double nearestPixels = CLICK_RADIUS;
        for (PlacedObject object : objects) {
            if (!Overlay.hasIcon(object, scene.tree(), false)) { // that of a selected group is not in the way
                continue;
            }
            Optional<ViewMapping.Point> point = view.project(object.position());
            if (point.isPresent() && object.position().subtract(ray.origin()).length() < meshDistance) {
                double pixels = Math.hypot(point.get().x() - mouseX, point.get().y() - mouseY);
                if (pixels < nearestPixels) {
                    nearest = object.object();
                    nearestPixels = pixels;
                }
            }
        }
        return Optional.ofNullable(nearest);
    }
}
