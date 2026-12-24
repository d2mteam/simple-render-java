package com.simplerender.ui.viewport;

import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.BoundingSphere;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.InputState;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.Picker;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.ViewMapping;
import com.simplerender.scene.ViewMode;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * The picture of the scene with everything you can do to it: click to select, fly and orbit, and
 * move, rotate or scale the selection with keys or by the handles around it, see {@link Gizmo}. In Edit Mode and
 * Pose Mode, the selection is a part of a mesh or some bones instead of objects; what is special about that is in the
 * {@link PartTools}.
 *
 * <p>Mouse and keys are handled on the JavaFX thread. Camera movement is passed on to the engine
 * with {@link #pollInput}; everything else changes the {@link Document}.
 */
public final class Viewport {
    private static final double WHEEL_STEP = 40.0; // scroll units per mouse wheel notch
    private static final double CLICK_RADIUS = 14.0; // pixels around an icon that count as hitting it
    private static final double BOX_START = 5.0; // pixels the mouse has to be dragged to select with a rectangle
    private static final double DRAG_START = 3.0; // the same for a handle: less is a click on what is behind it
    private static final String HINTS_IDLE = "Click: select (Shift adds)   Right button + W A S D Q E: fly   "
            + "Middle button: orbit (Shift: pan)   G move   R rotate   S scale   Shift+D duplicate   "
            + "X delete   F frame   Z view mode   Tab: edit";
    private static final String HINTS_FLYING = "W A S D: fly   E: up   Q: down   Release the right button to stop";
    private static final String HINTS_TRANSFORM = "Move the mouse   X Y Z: limit to an axis   Type a number for an "
            + "exact value   Click or Enter: accept   Right click or Esc: cancel";
    private static final String HINTS_HANDLE = "Drag   X Y Z: another axis   Type a number for an exact value   "
            + "Let go or Enter: accept   Right click or Esc: cancel";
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
    private final NavigationInput navigation = new NavigationInput();
    private final PartTools.View view = new ToolView();
    private final MeshTools meshTools;
    private final BoneTools boneTools;
    private final ReadOnlyObjectWrapper<EditorMode> mode = new ReadOnlyObjectWrapper<>(EditorMode.OBJECT);
    private final ViewBar viewBar;
    private final ViewBall viewBall = new ViewBall(new BallNavigation());
    private final Overlay overlay;
    private final StackPane root = new StackPane();
    private CameraSnapshot camera; // of the picture on screen
    private Transformation transformation;
    private String transformationName;
    private boolean transformationShown;   // the scene has changed since the last frame came
    private boolean transformationWaiting; // the mouse has moved since then
    private double wheelTurned;            // notches that have not reached the transformation yet
    private Point2D boxStart; // where the left button went down outside of Object Mode; null if it is not held
    private Hold hold;        // the same for a handle around the selection
    private double mouseX;
    private double mouseY;

    /**
     * A handle that the left button holds.
     *
     * @param center of the handles, when it was taken
     */
    private record Hold(Gizmo.Handle handle, Vector3f center, Point2D start) {
    }

    /**
     * @param viewMode   how the scene is drawn at first
     * @param onViewMode runs when the user chooses another way
     */
    public Viewport(Document document, StatusBar status, ViewMode viewMode, Consumer<ViewMode> onViewMode) {
        this.document = document;
        this.scene = document.scene();
        this.status = status;
        meshTools = new MeshTools(document, status, view, this::partsChanged);
        boneTools = new BoneTools(document, status, view, this::partsChanged);
        viewBar = new ViewBar(viewMode, onViewMode, this::focusView);
        overlay = new Overlay(boneTools);
        root.getChildren().addAll(frames.node(), overlay.node());
        for (Region bar : List.of(meshTools.bar(), boneTools.bar())) {
            StackPane.setAlignment(bar, Pos.TOP_LEFT);
            StackPane.setMargin(bar, new Insets(8));
            root.getChildren().add(bar);
        }
        VBox corner = new VBox(8, viewBar.node(), viewBall.node());
        corner.setAlignment(Pos.TOP_RIGHT);
        corner.setPickOnBounds(false); // the picture beside the ball can be clicked
        corner.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane.setAlignment(corner, Pos.TOP_RIGHT);
        StackPane.setMargin(corner, new Insets(8));
        root.getChildren().add(corner);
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
        viewBall.show(camera);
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
            tools().ifPresent(tools -> selected.remove(tools.object().id())); // its parts are drawn instead of a box
            long activeId = document.active().map(SceneObject::id).orElse(-1L);
            overlay.draw(mapping(), scene.shownObjects(), scene.tree(), selected, activeId, transformation);
            drawHandles(overlay.node().getGraphicsContext2D());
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
        hold = null;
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
        if (view.canStart() && !document.selection().isEmpty()) {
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
                .map(object -> tree.place(object).previewAt(time)).toList();
    }

    // ---- Edit Mode and Pose Mode ------------------------------------------------------------

    /** What clicks and keys are about: whole objects, or parts of one. */
    public ReadOnlyObjectProperty<EditorMode> modeProperty() {
        return mode.getReadOnlyProperty();
    }

    /** The tools for the parts of an object that is being changed; nothing in Object Mode. */
    private Optional<PartTools> tools() {
        return Stream.of(meshTools, boneTools).filter(tools -> tools.mode() != EditorMode.OBJECT).findFirst();
    }

    /** Starts Edit Mode or Pose Mode for the active object, or goes back to Object Mode if that is on already. */
    public void toggleMode(EditorMode wanted) {
        if (transformation != null) {
            return;
        }
        boolean forBones = wanted == EditorMode.POSE || boneTools.mode() != EditorMode.OBJECT || document.active()
                .filter(active -> active.content() instanceof ObjectContent.Bones).isPresent();
        if (forBones) {
            boneTools.toggle(wanted);
        } else {
            meshTools.toggle();
        }
    }

    /** Tab, Ctrl+Tab, and Z for the view mode. Returns whether it was one of them. */
    public boolean modeKey(KeyEvent event) {
        if (event.isShiftDown() || event.isAltDown()) {
            return false;
        }
        if (event.getCode() == KeyCode.TAB) {
            toggleMode(event.isShortcutDown() ? EditorMode.POSE : EditorMode.EDIT);
        } else if (event.getCode() == KeyCode.Z && !event.isShortcutDown()) {
            Point2D mouse = root.localToScreen(mouseX, mouseY);
            viewBar.askForMode(root, mouse.getX(), mouse.getY());
        } else {
            return false;
        }
        return true;
    }

    /** Keys while parts of an object are changed. Returns whether the key was used. */
    public boolean partKey(KeyEvent event) {
        if (modeKey(event) || tools().filter(tools -> tools.key(event)).isPresent()) {
            return true;
        }
        if (event.isAltDown() || event.isShortcutDown() || event.isShiftDown()) {
            return false;
        }
        switch (event.getCode()) {
            case G -> startMove();
            case R -> startRotate();
            case S -> startScale();
            default -> {
                return false;
            }
        }
        return true;
    }

    private void partsChanged() {
        EditorMode now = tools().map(PartTools::mode).orElse(EditorMode.OBJECT);
        if (mode.get() != now) {
            mode.set(now);
            boxStart = null;
            showHints();
        }
    }

    /** What the tools may use. */
    private final class ToolView implements PartTools.View {
        @Override
        public ViewMapping mapping() {
            return Viewport.this.mapping();
        }

        @Override
        public double mouseX() {
            return mouseX;
        }

        @Override
        public double mouseY() {
            return mouseY;
        }

        @Override
        public boolean canStart() {
            return transformation == null && camera != null && !navigation.isLooking() && boxStart == null
                    && hold == null;
        }

        @Override
        public boolean seesThrough() {
            return viewBar.mode() == ViewMode.WIREFRAME;
        }

        @Override
        public void start(Transformation.Kind kind, String name, Transformation.Target target,
                Transformation.Axis axis) {
            Viewport.this.start(kind, name, target, axis);
        }

        @Override
        public void focus() {
            focusView();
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

    private void selectParts(PartTools tools, MouseEvent event) {
        Optional<Rectangle2D> box = selectionBox();
        boxStart = null;
        if (box.isPresent()) {
            tools.box(box.get(), event.isShiftDown(), event.isShortcutDown());
        } else {
            tools.click(event);
        }
        draw();
    }

    // ---- The handles around the selection ---------------------------------------------------

    /** Handles in the middle of what is selected, if there is something. */
    private Optional<Gizmo> gizmo() {
        return pivot().map(center -> new Gizmo(mapping(), center, viewBar.handles()));
    }

    private Optional<Vector3f> pivot() {
        if (tools().isPresent()) {
            return tools().get().pivot();
        }
        return document.selection().isEmpty() ? Optional.empty()
                : Optional.of(ObjectTarget.center(document.tree(), document.selection()));
    }

    private void drawHandles(GraphicsContext gc) {
        if (transformation == null) {
            gizmo().ifPresent(gizmo -> {
                Gizmo.Handle atMouse = root.isHover() ? gizmo.handleAt(mouseX, mouseY).orElse(null) : null;
                gizmo.draw(gc, hold != null ? hold.handle() : atMouse);
            });
        } else if (hold != null) {
            Vector3f center = hold.center().add(transformation.shift());
            new Gizmo(mapping(), center, viewBar.handles()).drawOnly(gc, hold.handle());
        }
    }

    /** The left button went down: takes the handle at the mouse, if there is one. */
    private boolean takeHandle(MouseEvent event) {
        if (!view.canStart() || event.isShiftDown() || event.isShortcutDown() || event.isAltDown()) {
            return false; // these keys are for selecting
        }
        hold = gizmo().flatMap(gizmo -> gizmo.handleAt(mouseX, mouseY))
                .map(handle -> new Hold(handle, pivot().orElseThrow(), new Point2D(mouseX, mouseY))).orElse(null);
        return hold != null;
    }

    /** The mouse has gone far enough to show that it drags the handle. */
    private void startWithHandle() {
        Gizmo.Handle handle = hold.handle();
        target(handle.kind()).ifPresent(target -> {
            begin(handle.kind(), handle.kind().label(), target, handle.axis(), hold.start(), HINTS_HANDLE);
            if (handle.kind() == Transformation.Kind.ROTATE && handle.axis() != null) {
                transformation.holdRing(Gizmo.RING);
            }
            transformation.mouseTo(mouseX, mouseY);
            updateTransformation();
        });
    }

    /** The left button has let go of the handle. Without having dragged it, this is a click on what is behind. */
    private void releaseHandle(MouseEvent event) {
        if (transformation != null) {
            finishTransformation(true);
        } else {
            hold = null;
            tools().ifPresentOrElse(tools -> tools.click(event), () -> select(false));
            draw();
        }
    }

    // ---- Moving, rotating and scaling -------------------------------------------------------

    private void startWithSelection(Transformation.Kind kind) {
        if (view.canStart()) {
            target(kind).ifPresent(target -> start(kind, kind.label(), target, null));
        }
    }

    /** What is selected, to transform it. */
    private Optional<Transformation.Target> target(Transformation.Kind kind) {
        if (tools().isPresent()) {
            return tools().get().grab(kind).map(Transformation.Target.class::cast);
        }
        return document.selection().isEmpty() ? Optional.empty()
                : Optional.of(ObjectTarget.of(document.tree(), document.selection()));
    }

    private void start(Transformation.Kind kind, String name, Transformation.Target target,
            Transformation.Axis axis) {
        begin(kind, name, target, axis, new Point2D(mouseX, mouseY), switch (kind) {
            case INSET -> HINTS_INSET;
            case BEVEL -> HINTS_BEVEL;
            case LOOP_CUT -> HINTS_LOOP_CUT;
            case MOVE, ROTATE, SCALE -> HINTS_TRANSFORM;
        });
        updateTransformation();
    }

    /** @param from where the mouse begins */
    private void begin(Transformation.Kind kind, String name, Transformation.Target target,
            Transformation.Axis axis, Point2D from, String hints) {
        transformation = new Transformation(kind, target, axis, mapping(), from.getX(), from.getY());
        transformationName = name;
        setBarsClickable(false); // a click on them accepts, as everywhere
        wheelTurned = 0.0;
        status.showHints(hints);
    }

    private void setBarsClickable(boolean clickable) {
        for (Node bar : List.of(meshTools.bar(), boneTools.bar(), viewBar.node(), viewBall.node())) {
            bar.setMouseTransparent(!clickable);
        }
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
        hold = null;
        setBarsClickable(true);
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
        hold = null;
        switch (event.getButton()) {
            case PRIMARY -> {
                if (takeHandle(event)) {
                    draw();
                } else if (tools().isEmpty()) {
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
            case MIDDLE -> aimAtSelection();
            default -> { }
        }
    }

    /** From now on, the camera turns around what is selected. */
    private void aimAtSelection() {
        document.active().ifPresent(object -> scene.setCameraPivot(tools().map(PartTools::center)
                .orElseGet(() -> BoundingSphere.around(shown(document.selection())).center())));
    }

    /** Dragging anywhere shifts the camera. */
    private void pan(double dx, double dy) {
        navigation.pan(dx / Math.max(root.getHeight(), 1), dy / Math.max(root.getHeight(), 1));
    }

    /** What the ball with the axes does. */
    private final class BallNavigation implements ViewBall.Navigation {
        @Override
        public void begin() {
            focusView();
            aimAtSelection();
        }

        @Override
        public void turn(double dx, double dy, boolean shift) {
            if (shift) {
                pan(dx, dy);
            } else {
                navigation.orbit(dx, dy);
            }
        }

        @Override
        public void lookFrom(Vector3f side) {
            scene.viewFrom(side);
        }
    }

    private void mouseDragged(MouseEvent event) {
        double dx = event.getX() - mouseX;
        double dy = event.getY() - mouseY;
        remember(event);
        if (transformation != null) {
            updateTransformationFromMouse();
        } else if (hold != null) {
            if (hold.start().distance(mouseX, mouseY) > DRAG_START) {
                startWithHandle();
            }
        } else if (boxStart != null) {
            draw();
        } else if (event.getButton() == MouseButton.SECONDARY) {
            navigation.look(dx, dy);
        } else if (event.getButton() == MouseButton.MIDDLE && event.isShiftDown()) {
            pan(dx, dy);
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
        if (event.getButton() == MouseButton.PRIMARY && hold != null) {
            releaseHandle(event);
        } else if (event.getButton() == MouseButton.PRIMARY && boxStart != null) {
            tools().ifPresent(tools -> selectParts(tools, event));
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
        status.showHints(tools().map(PartTools::hints).orElse(HINTS_IDLE));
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
        SceneObject hit = iconAt(view, ray, meshDistance, objects).or(() -> armatureAt(view, objects, mesh.isPresent()))
                .orElse(mesh.map(Picker.Hit::object).orElse(null));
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

    /** The armature with a bone at the mouse. One in a mesh gives way to the mesh when it is clicked again. */
    private Optional<SceneObject> armatureAt(ViewMapping view, List<PlacedObject> objects, boolean meshThere) {
        long active = document.active().map(SceneObject::id).orElse(SceneObject.NO_PARENT);
        return objects.stream().filter(object -> object.content() instanceof ObjectContent.Bones)
                .filter(object -> !meshThere || object.id() != active)
                .filter(object -> new BoneView(view, object, false).boneAt(mouseX, mouseY).isPresent())
                .map(PlacedObject::object).findFirst();
    }
}
