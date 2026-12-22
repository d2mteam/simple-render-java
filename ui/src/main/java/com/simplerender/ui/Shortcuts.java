package com.simplerender.ui;

import com.simplerender.ui.edit.Document;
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
 * typing a name never moves the camera or deletes an object.
 */
final class Shortcuts {
    private static final Set<KeyCode> FLY_KEYS =
            Set.of(KeyCode.W, KeyCode.A, KeyCode.S, KeyCode.D, KeyCode.Q, KeyCode.E);

    private final Document document;
    private final Viewport viewport;
    private final StatusBar status;

    Shortcuts(Document document, Viewport viewport, StatusBar status) {
        this.document = document;
        this.viewport = viewport;
        this.status = status;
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
        if (scene.getFocusOwner() instanceof TextInputControl) {
            if (key == KeyCode.ENTER || key == KeyCode.ESCAPE) {
                Platform.runLater(viewport::focusView); // done typing: the view gets the keys back
            }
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
        if (handleEditing(event) || (viewport.isHovered() && handleViewKey(event))) {
            event.consume();
        }
    }

    private boolean handleEditing(KeyEvent event) {
        KeyCode key = event.getCode();
        if (event.isShortcutDown() && key == KeyCode.Z) {
            if (event.isShiftDown()) {
                redo();
            } else {
                undo();
            }
        } else if (event.isShortcutDown() && key == KeyCode.Y) {
            redo();
        } else if (!event.isShortcutDown() && !event.isAltDown() && !event.isShiftDown()
                && (key == KeyCode.DELETE || key == KeyCode.X)) {
            deleteSelection();
        } else {
            return false;
        }
        return true;
    }

    private boolean handleViewKey(KeyEvent event) {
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

    private void deleteSelection() {
        int count = document.selection().size();
        if (count > 0) {
            document.deleteSelection();
            document.commit("Delete");
            status.show("Deleted " + count + " object(s)");
        }
    }
}
