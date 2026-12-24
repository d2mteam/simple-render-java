package com.simplerender.ui.panel;

import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.List;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

/** What can be done with whole objects as parts of a tree: with keys as in Blender, or from a menu. */
public final class ObjectActions {
    private record Action(String label, KeyCombination keys, Runnable run) {
    }

    private final Document document;
    private final StatusBar status;
    private final List<Action> actions = List.of(
            new Action("Group", new KeyCodeCombination(KeyCode.G, KeyCombination.SHORTCUT_DOWN), this::group),
            new Action("Make children of the active object",
                    new KeyCodeCombination(KeyCode.P, KeyCombination.SHORTCUT_DOWN), this::setParent),
            new Action("Clear parent", new KeyCodeCombination(KeyCode.P, KeyCombination.ALT_DOWN), this::clearParent),
            new Action("Select parent", new KeyCodeCombination(KeyCode.OPEN_BRACKET), this::selectParents),
            new Action("Select children", new KeyCodeCombination(KeyCode.CLOSE_BRACKET), this::selectChildren),
            new Action("Delete", new KeyCodeCombination(KeyCode.X), this::delete));

    public ObjectActions(Document document, StatusBar status) {
        this.document = document;
        this.status = status;
    }

    /** All actions with their keys, for a click with the right mouse button. */
    ContextMenu menu() {
        ContextMenu menu = new ContextMenu();
        for (Action action : actions) {
            // Not as an accelerator, which would also work while a name is typed.
            MenuItem item = new MenuItem(action.label() + "   (" + action.keys().getDisplayText() + ")");
            item.setOnAction(event -> action.run().run());
            menu.getItems().add(item);
        }
        return menu;
    }

    /** Runs what belongs to a key. Returns whether there is something. */
    public boolean key(KeyEvent event) {
        for (Action action : actions) {
            if (action.keys().match(event)) {
                action.run().run();
                return true;
            }
        }
        return false;
    }

    private void group() {
        document.groupSelection();
        status.show(document.commit("Group") ? "Grouped" : "Select objects to group them");
    }

    private void setParent() {
        List<SceneObject> selected = document.selection();
        if (selected.size() < 2) {
            status.show("Select some objects, and last the one that they shall belong to");
            return;
        }
        makeChildren(selected.subList(0, selected.size() - 1), selected.getLast());
    }

    /** Makes objects belong to another one, as one undo step. */
    void makeChildren(List<SceneObject> objects, SceneObject parent) {
        document.setParent(objects, parent.id());
        document.commit("Set parent");
        SceneTree tree = document.tree();
        List<SceneObject> all = objects.stream().map(object -> document.find(object.id()).orElseThrow())
                .flatMap(object -> tree.branch(object).stream()).toList();
        List<SceneObject> bound = all.stream().filter(object -> object.binding() != null).toList();
        if (parent.content() instanceof ObjectContent.Bones
                && all.stream().anyMatch(object -> object.motion() != null)) {
            status.show("Animated meshes keep their own bones. \"Convert to mesh\" in the Object tab makes them "
                    + "ordinary ones, which can follow others");
        } else if (parent.content() instanceof ObjectContent.Bones && !bound.isEmpty()) {
            status.show((bound.size() == 1 ? bound.getFirst().name() + " follows" : bound.size() + " meshes follow")
                    + " the bones of " + parent.name() + " now. Ctrl+Tab: pose them");
        } else {
            status.show((objects.size() == 1 ? objects.getFirst().name() + " belongs" : "They belong")
                    + " to " + parent.name() + " now, and will follow it");
        }
    }

    void clearParent() {
        document.setParent(document.selection(), SceneObject.NO_PARENT);
        status.show(document.commit("Clear parent") ? "Clear parent" : "Nothing selected belongs to another object");
    }

    private void selectParents() {
        List<Long> parents = document.selection().stream().map(SceneObject::parent)
                .filter(id -> id != SceneObject.NO_PARENT).distinct().toList();
        if (parents.isEmpty()) {
            status.show("Nothing selected belongs to another object");
        } else {
            document.select(parents);
        }
    }

    private void selectChildren() {
        List<Long> children = document.selection().stream()
                .flatMap(object -> document.tree().children(object.id()).stream()).map(SceneObject::id).toList();
        if (children.isEmpty()) {
            status.show("Nothing belongs to what is selected");
        } else {
            document.select(children);
        }
    }

    /** Deletes the selected objects with all that belongs to them. */
    public void delete() {
        if (!document.selection().isEmpty()) {
            int count = document.deleteSelection();
            document.commit("Delete");
            status.show("Deleted " + count + " object(s)");
        }
    }
}
