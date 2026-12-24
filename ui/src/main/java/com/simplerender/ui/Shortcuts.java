package com.simplerender.ui;

import com.simplerender.ui.edit.Document;
import com.simplerender.ui.nodes.NodeEditor;
import com.simplerender.ui.panel.ObjectActions;
import com.simplerender.ui.viewport.EditorMode;
import com.simplerender.ui.viewport.Viewport;
import com.simplerender.ui.widget.StatusBar;
import java.util.Set;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/**
 * Keyboard shortcuts of the whole window. They are ignored while a text field has the focus, so
 * typing a name never moves the camera or deletes an object. While the node editor has the focus or the mouse
 * is over it, it gets the keys (X deletes nodes, not objects); only undo and redo stay the window's. In Edit Mode
 * and Pose Mode the keys mean parts of the mesh or bones, never whole objects. The keys of the File menu work
 * everywhere, except while flying or transforming.
 */
final class Shortcuts {
    private static final Set<KeyCode> FLY_KEYS =
            Set.of(KeyCode.W, KeyCode.A, KeyCode.S, KeyCode.D, KeyCode.Q, KeyCode.E);

    private final Document document;
    private final Viewport viewport;
    private final StatusBar status;
    private final NodeEditor nodeEditor;
    private final ProjectFiles projects;
    private final Timeline timeline;
    private final ObjectActions objects;

    Shortcuts(Document document, Viewport viewport, StatusBar status, NodeEditor nodeEditor, ProjectFiles projects,
            Timeline timeline, ObjectActions objects) {
        this.document = document;
        this.viewport = viewport;
        this.status = status;
        this.nodeEditor = nodeEditor;
        this.projects = projects;
        this.timeline = timeline;
        this.objects = objects;
    }

    void install(Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> pressed(scene, event));
        // A key that was let go is always noticed, wherever the focus is, so no fly key stays held.
        scene.addEventFilter(KeyEvent.KEY_RELEASED, event -> viewport.flyKey(event.getCode(), false));
    }

    void undo() {
        document.undo().ifPresentOrElse(name -> status.show("Undo: " + name), () -> status.show("Nothing to undo"));
    }

    void redo() {
        document.redo().ifPresentOrElse(name -> status.show("Redo: " + name), () -> status.show("Nothing to redo"));
    }

    private void pressed(Scene scene, KeyEvent event) {
        KeyCode key = event.getCode();
        if (ProjectFiles.isShortcut(event)) {
            if (!viewport.isFlying() && !viewport.isTransforming()) {
                projects.shortcut(event);
            }
            event.consume();
            return;
        }
        if (scene.getFocusOwner() instanceof TextInputControl) {
            if (key == KeyCode.ENTER || key == KeyCode.ESCAPE) {
                Platform.runLater(viewport::focusView); // done typing: the view gets the keys back
            }
            return;
        }
        if (key == KeyCode.SPACE && !viewport.isTransforming() && timeline.toggle()) {
            event.consume();
            return;
        }
        if (viewport.isFlying()) {
            viewport.flyKey(key, true);
            if (FLY_KEYS.contains(key)) {
                event.consume();
            }
            return;
        }
        if (viewport.isTransforming()) {
            viewport.transformKey(event);
            event.consume();
            return;
        }
        if (nodeEditor.isActive()) {
            if (nodeEditor.key(event) || handleHistory(event)) {
                event.consume();
            }
            return;
        }
        if (viewport.modeProperty().get() != EditorMode.OBJECT) {
            if (handleHistory(event) || ((viewport.isHovered() || isDelete(event)) && viewport.partKey(event))) {
                event.consume();
            }
            return;
        }
        if (handleHistory(event) || handleDelete(event) || objects.key(event)
                || (viewport.isHovered() && handleViewKey(event))) {
            event.consume();
        }
    }

    private boolean handleHistory(KeyEvent event) {
        KeyCode key = event.getCode();
        if (event.isShortcutDown() && key == KeyCode.Z) {
            if (event.isShiftDown()) {
                redo();
            } else {
                undo();
            }
        } else if (event.isShortcutDown() && key == KeyCode.Y) {
            redo();
        } else {
            return false;
        }
        return true;
    }

    private static boolean isDelete(KeyEvent event) {
        return !event.isShortcutDown() && !event.isAltDown() && !event.isShiftDown()
                && (event.getCode() == KeyCode.DELETE || event.getCode() == KeyCode.X);
    }

    private boolean handleDelete(KeyEvent event) {
        if (isDelete(event)) {
            objects.delete();
        }
        return isDelete(event);
    }

    private boolean handleViewKey(KeyEvent event) {
        if (viewport.modeKey(event)) {
            return true;
        }
        if (event.isShortcutDown() || event.isAltDown()) {
            return false;
        }
        switch (event.getCode()) {
            case G -> viewport.startMove();
            case R -> viewport.startRotate();
            case S -> viewport.startScale();
            case F -> viewport.frameSelection();
            case D -> {
                if (!event.isShiftDown()) {
                    return false;
                }
                viewport.startDuplicate();
            }
            default -> {
                return false;
            }
        }
        return true;
    }
}
