package com.simplerender.ui.viewport;

import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.Optional;
import javafx.geometry.Rectangle2D;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

/** The keys, clicks and buttons of Edit Mode and Pose Mode for bones, see {@link BoneEditor}. */
final class BoneTools implements PartTools {
    private static final String HINTS_EDIT = "Click or drag: select (Shift adds)   A all   G move   R rotate   "
            + "S scale   E or Ctrl+click: new bone   X delete   Ctrl+Tab: pose   Tab: done";
    private static final String HINTS_POSE = "Click or drag: select (Shift adds)   A all   R rotate   G move or pull   "
            + "S scale   Alt+R, Alt+G, Alt+S: clear   Tab: edit bones   Ctrl+Tab: done";

    private final Document document;
    private final StatusBar status;
    private final View view;
    private final BoneEditor editor;
    private final BoneBar bar;

    /** @param changed runs after the mode, the armature or the selection has changed */
    BoneTools(Document document, StatusBar status, View view, Runnable changed) {
        this.document = document;
        this.status = status;
        this.view = view;
        editor = new BoneEditor(document, status);
        bar = new BoneBar(editor, this::startExtrude, view::focus);
        editor.addListener(() -> {
            bar.refresh();
            changed.run();
        });
    }

    /** Starts Edit Mode or Pose Mode for the active armature, or stops it. */
    void toggle(EditorMode wanted) {
        editor.toggle(wanted);
    }

    /** How the bones of an object are drawn if they are being changed. */
    Optional<BoneView.Look> look(long id) {
        return mode() != EditorMode.OBJECT && object().id() == id ? Optional.of(editor.look()) : Optional.empty();
    }

    @Override
    public EditorMode mode() {
        return editor.mode();
    }

    @Override
    public SceneObject object() {
        return editor.object();
    }

    @Override
    public Region bar() {
        return bar.node();
    }

    @Override
    public String hints() {
        return mode() == EditorMode.POSE ? HINTS_POSE : HINTS_EDIT;
    }

    @Override
    public Optional<Transformation.Target> grab(Transformation.Kind kind) {
        return editor.grab(kind);
    }

    @Override
    public Optional<Vector3f> pivot() {
        return editor.pivot();
    }

    @Override
    public Vector3f center() {
        return editor.center();
    }

    // ---- Keys and clicks --------------------------------------------------------------------

    @Override
    public boolean key(KeyEvent event) {
        if (event.isShortcutDown() || event.isShiftDown()) {
            return false;
        }
        boolean posing = mode() == EditorMode.POSE;
        if (event.isAltDown()) {
            return posing && clearKey(event);
        }
        switch (event.getCode()) {
            case A -> editor.selectAllOrNone();
            case E -> {
                if (!posing) {
                    startExtrude();
                }
            }
            case X, DELETE -> {
                if (posing) {
                    status.show("Bones are deleted in Edit Mode (Tab)");
                } else {
                    editor.delete();
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** As in Blender: the key that turns bones takes the turn back together with Alt, and so on. */
    private boolean clearKey(KeyEvent event) {
        switch (event.getCode()) {
            case R -> editor.clear("Clear rotation", pose -> pose.withRotation(Vector3f.ZERO));
            case G -> editor.clear("Clear position", pose -> pose.withPosition(Vector3f.ZERO));
            case S -> editor.clear("Clear scale", pose -> pose.withScale(Vector3f.ONE));
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public void click(MouseEvent event) {
        if (event.isShortcutDown() && mode() == EditorMode.EDIT) {
            extrudeToMouse();
        } else {
            editor.click(view.mapping(), view.mouseX(), view.mouseY(), event.isShiftDown());
        }
    }

    @Override
    public void box(Rectangle2D box, boolean add, boolean remove) {
        editor.box(view.mapping(), box.getMinX(), box.getMinY(), box.getMaxX(), box.getMaxY(), add, remove);
    }

    // ---- What goes on with the mouse --------------------------------------------------------

    private void startExtrude() {
        if (view.canStart()) {
            editor.extrude().ifPresent(target ->
                    view.start(Transformation.Kind.MOVE, "Extrude", target, null));
        }
    }

    /** A bone from the selected joint to the mouse, so that a skeleton can be drawn with a click for every joint. */
    private void extrudeToMouse() {
        editor.extrude().ifPresent(target -> {
            Vector3f place = view.mapping().pointAtDepthOf(target.center(), view.mouseX(), view.mouseY());
            document.change(target.moved(place.subtract(target.center())));
            document.commit("Extrude");
            status.show("Extrude");
        });
    }
}
