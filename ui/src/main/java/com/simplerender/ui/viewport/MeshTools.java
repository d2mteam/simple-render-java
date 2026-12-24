package com.simplerender.ui.viewport;

import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.Optional;
import javafx.geometry.Rectangle2D;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

/** The keys, clicks and buttons of Edit Mode for meshes, curves and patches, see {@link MeshEditor}. */
final class MeshTools implements PartTools {
    private static final String HINTS_MESH = "1 2 3: mode  A all  L linked  Alt+click: loop  G R S  "
            + "E extrude  I inset  Ctrl+B bevel  Ctrl+R loop cut  Shift+D copy  M merge  F fill  X delete  Tab: done";
    private static final String HINTS_POINTS = "Click or drag: select (Shift adds, Ctrl+drag removes)   A all   "
            + "G move   R rotate   S scale   E or Ctrl+click: extend   F close   X delete   Tab: done";

    private final Document document;
    private final StatusBar status;
    private final View view;
    private final MeshEditor editor;
    private final EditBar bar;

    /** @param changed runs after the mode, the shape or the selection has changed */
    MeshTools(Document document, StatusBar status, View view, Runnable changed) {
        this.document = document;
        this.status = status;
        this.view = view;
        editor = new MeshEditor(document, status, view::seesThrough);
        bar = new EditBar(editor, new EditBar.Starters(this::startExtrude, this::startInset, this::startBevel,
                () -> startLoopCut(false), this::startDuplicate), view::focus);
        editor.addListener(() -> {
            bar.refresh();
            changed.run();
        });
    }

    /** Starts to edit the shape of the active object, or stops. */
    void toggle() {
        editor.toggle();
    }

    @Override
    public EditorMode mode() {
        return editor.isActive() ? EditorMode.EDIT : EditorMode.OBJECT;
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
        return editor.isSpline() ? HINTS_POINTS : HINTS_MESH;
    }

    @Override
    public Optional<MeshTarget> grab(Transformation.Kind kind) {
        return editor.grab();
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
        if (event.isAltDown()) {
            return false;
        }
        if (event.isShortcutDown() || event.isShiftDown()) {
            return keyWithModifier(event);
        }
        switch (event.getCode()) {
            case DIGIT1 -> editor.selectBy(MeshSelection.Kind.VERTEX);
            case DIGIT2 -> editor.selectBy(MeshSelection.Kind.EDGE);
            case DIGIT3 -> editor.selectBy(MeshSelection.Kind.FACE);
            case A -> editor.selectAllOrNone();
            case E -> startExtrude();
            case I -> startInset();
            case F -> editor.fill();
            case X, DELETE -> editor.delete();
            case M -> editor.merge();
            case L -> {
                if (view.canStart()) {
                    editor.selectLinked(view.mapping(), view.mouseX(), view.mouseY());
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Ctrl+B, Ctrl+R and Shift+D; other keys with Ctrl or Shift are not Edit Mode's. */
    private boolean keyWithModifier(KeyEvent event) {
        KeyCode key = event.getCode();
        if (event.isShortcutDown() && !event.isShiftDown() && key == KeyCode.B) {
            startBevel();
        } else if (event.isShortcutDown() && !event.isShiftDown() && key == KeyCode.R) {
            startLoopCut(true);
        } else if (event.isShiftDown() && !event.isShortcutDown() && key == KeyCode.D) {
            startDuplicate();
        } else {
            return false;
        }
        return true;
    }

    @Override
    public void click(MouseEvent event) {
        double x = view.mouseX();
        double y = view.mouseY();
        if (event.isShortcutDown()) {
            extrudeToMouse();
        } else if ((event.isAltDown() || event.getClickCount() == 2) && !editor.isSpline()) {
            editor.selectLoop(view.mapping(), x, y, event.isShiftDown());
        } else {
            editor.click(view.mapping(), x, y, event.isShiftDown());
        }
    }

    @Override
    public void box(Rectangle2D box, boolean add, boolean remove) {
        editor.box(view.mapping(), box.getMinX(), box.getMinY(), box.getMaxX(), box.getMaxY(), add, remove);
    }

    // ---- What goes on with the mouse --------------------------------------------------------

    private void startBevel() {
        if (view.canStart()) {
            editor.bevel().ifPresent(target -> view.start(Transformation.Kind.BEVEL, "Bevel", target, null));
        }
    }

    /** @param atMouse whether the edge under the mouse counts; not after a click on the button */
    private void startLoopCut(boolean atMouse) {
        if (view.canStart()) {
            editor.loopCut(atMouse ? view.mapping() : null, view.mouseX(), view.mouseY())
                    .ifPresent(target -> view.start(Transformation.Kind.LOOP_CUT, "Loop cut", target, null));
        }
    }

    private void startDuplicate() {
        if (view.canStart()) {
            editor.duplicate().ifPresent(target ->
                    view.start(Transformation.Kind.MOVE, "Duplicate", target, null));
        }
    }

    private void startExtrude() {
        if (view.canStart()) {
            editor.extrude().ifPresent(target ->
                    view.start(Transformation.Kind.MOVE, "Extrude", target, target.normal().orElse(null)));
        }
    }

    /** Extrudes the selection straight to the mouse, so that a curve can be drawn with a click for every point. */
    private void extrudeToMouse() {
        editor.extrude().ifPresent(target -> {
            Vector3f place = view.mapping().pointAtDepthOf(target.center(), view.mouseX(), view.mouseY());
            document.change(target.moved(place.subtract(target.center())));
            document.commit("Extrude");
            status.show("Extrude");
        });
    }

    private void startInset() {
        if (view.canStart()) {
            editor.inset().ifPresent(target -> view.start(Transformation.Kind.INSET, "Inset", target, null));
        }
    }
}
