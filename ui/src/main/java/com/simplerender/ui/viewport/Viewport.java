package com.simplerender.ui.viewport;

import com.simplerender.math.Ray;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.BoundingSphere;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.InputState;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.Picker;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 * move, rotate or scale the selection with the keyboard.
 *
 * <p>Mouse and keys are handled on the JavaFX thread. Camera movement is passed on to the engine
 * with {@link #pollInput}; everything else changes the {@link Document}.
 */
public final class Viewport {
    private static final double WHEEL_STEP = 40.0; // scroll units per mouse wheel notch
    private static final double CLICK_RADIUS = 14.0; // pixels around a light's icon that count as hitting it
    private static final String HINTS_IDLE = "Click: select (Shift adds)   Right button + W A S D Q E: fly   "
            + "Middle button: orbit (Shift: pan)   G move   R rotate   S scale   Shift+D duplicate   "
            + "X delete   F frame";
    private static final String HINTS_FLYING = "W A S D: fly   E: up   Q: down   Release the right button to stop";
    private static final String HINTS_TRANSFORM = "Move the mouse   X Y Z: limit to an axis   Type a number for an "
            + "exact value   Click or Enter: accept   Right click or Esc: cancel";

    private final Document document;
    private final Scene scene;
    private final StatusBar status;
    private final FrameView frames = new FrameView(this::frameShown);
    private final Overlay overlay = new Overlay();
    private final NavigationInput navigation = new NavigationInput();
    private final StackPane root = new StackPane(frames.node(), overlay.node());
    private CameraSnapshot camera; // of the picture on screen
    private Transformation transformation;
    private String transformationName;
    private double mouseX;
    private double mouseY;

    public Viewport(Document document, StatusBar status) {
        this.document = document;
        this.scene = document.scene();
        this.status = status;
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
        draw();
    }

    private void draw() {
        if (camera != null) {
            Set<Long> selected = new HashSet<>();
            document.selection().forEach(object -> selected.add(object.id()));
            long activeId = document.active().map(SceneObject::id).orElse(-1L);
            overlay.draw(mapping(), document.objects(), selected, activeId, transformation);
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
            case X -> axis(Transformation.Axis.X);
            case Y -> axis(Transformation.Axis.Y);
            case Z -> axis(Transformation.Axis.Z);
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
        start(Transformation.Kind.MOVE, "Move");
    }

    public void startRotate() {
        start(Transformation.Kind.ROTATE, "Rotate");
    }

    public void startScale() {
        start(Transformation.Kind.SCALE, "Scale");
    }

    /** Copies the selection and moves the copies with the mouse. */
    public void startDuplicate() {
        if (transformation == null && camera != null && !document.selection().isEmpty()) {
            document.duplicateSelection();
            start(Transformation.Kind.MOVE, "Duplicate");
        }
    }

    /** Moves the camera back until the selection (or, with nothing selected, everything) is in view. */
    public void frameSelection() {
        frame(document.selection().isEmpty() ? document.objects() : document.selection());
    }

    /** Frames objects that were just added, such as a loaded model. */
    public void frame(List<SceneObject> objects) {
        if (!objects.isEmpty()) {
            float aspectRatio = (float) (root.getWidth() / Math.max(root.getHeight(), 1));
            scene.frameCamera(BoundingSphere.around(objects), aspectRatio);
        }
    }

    // ---- Moving, rotating and scaling -------------------------------------------------------

    private void start(Transformation.Kind kind, String name) {
        if (transformation != null || camera == null || document.selection().isEmpty() || navigation.isLooking()) {
            return;
        }
        transformation = new Transformation(kind, document.selection(), mapping(), mouseX, mouseY);
        transformationName = name;
        status.showHints(HINTS_TRANSFORM);
        updateTransformation();
    }

    private void axis(Transformation.Axis axis) {
        transformation.toggleAxis(axis);
        updateTransformation();
    }

    /** Shows the result of the transformation as it is now. */
    private void updateTransformation() {
        document.change(transformation.result());
        status.show(transformation.describe());
        draw();
    }

    private void finishTransformation(boolean accept) {
        if (!accept) {
            document.change(transformation.originals());
        }
        document.commit(transformationName);
        status.show(accept ? transformationName : transformationName + " cancelled");
        transformation = null;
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
        switch (event.getButton()) {
            case PRIMARY -> select(event.isShiftDown());
            case SECONDARY -> {
                navigation.setLooking(true);
                root.setCursor(Cursor.NONE);
                status.showHints(HINTS_FLYING);
            }
            case MIDDLE -> document.active().ifPresent(object ->
                    scene.setCameraPivot(BoundingSphere.around(document.selection()).center()));
            default -> { }
        }
    }

    private void mouseDragged(MouseEvent event) {
        double dx = event.getX() - mouseX;
        double dy = event.getY() - mouseY;
        remember(event);
        if (transformation != null) {
            updateTransformationFromMouse();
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
        if (event.getButton() == MouseButton.SECONDARY) {
            navigation.setLooking(false);
            root.setCursor(Cursor.DEFAULT);
            showHints();
        }
    }

    private void remember(MouseEvent event) {
        mouseX = event.getX();
        mouseY = event.getY();
    }

    private void updateTransformationFromMouse() {
        transformation.mouseTo(mouseX, mouseY);
        updateTransformation();
    }

    private void showHints() {
        status.showHints(HINTS_IDLE);
    }

    // ---- Selecting --------------------------------------------------------------------------

    /** Selects what is under the mouse: a mesh, or the icon of a light or emitter. Nothing deselects. */
    private void select(boolean add) {
        if (camera == null) {
            return;
        }
        ViewMapping view = mapping();
        Ray ray = view.rayThrough(mouseX, mouseY);
        Optional<Picker.Hit> mesh = Picker.pick(ray, document.objects());
        float meshDistance = mesh.map(Picker.Hit::distance).orElse(Float.POSITIVE_INFINITY);
        SceneObject hit = iconAt(view, ray, meshDistance).orElse(mesh.map(Picker.Hit::object).orElse(null));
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

    /** The light or emitter whose icon is closest to the mouse and not behind a mesh. */
    private Optional<SceneObject> iconAt(ViewMapping view, Ray ray, float meshDistance) {
        SceneObject nearest = null;
        double nearestPixels = CLICK_RADIUS;
        for (SceneObject object : document.objects()) {
            if (!object.visible() || object.content() instanceof ObjectContent.Mesh) {
                continue;
            }
            Vector3f position = object.transform().position();
            Optional<ViewMapping.Point> point = view.project(position);
            if (point.isPresent() && position.subtract(ray.origin()).length() < meshDistance) {
                double pixels = Math.hypot(point.get().x() - mouseX, point.get().y() - mouseY);
                if (pixels < nearestPixels) {
                    nearest = object;
                    nearestPixels = pixels;
                }
            }
        }
        return Optional.ofNullable(nearest);
    }
}
