package com.simplerender.ui.panel;

import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.ui.edit.Document;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * The objects as a tree, like Blender's Outliner: a switch for its visibility, a letter for what it is, and its
 * name, which is renamed by double clicking. Dragging objects onto another one makes them belong to it; dragging
 * them below the last line, to none. The selection is the same as the viewport's.
 */
public final class ObjectTree {
    /** Tells our own drags from others; what is dragged is the selection. */
    private static final DataFormat OBJECTS = new DataFormat("application/x-simple-render-objects");
    private static final PseudoClass DROP_TARGET = PseudoClass.getPseudoClass("drop-target");
    private static final PseudoClass HIDDEN = PseudoClass.getPseudoClass("hidden");

    /** What kind of thing an object is, for the letter in front of its name. */
    private enum Kind {
        MESH("M"), LIGHT("L"), EMITTER("E"), ARMATURE("A"), GROUP("G");

        private final String letter;

        Kind(String letter) {
            this.letter = letter;
        }

        static Kind of(ObjectContent content) {
            return switch (content) {
                case ObjectContent.Mesh mesh -> MESH;
                case ObjectContent.Lamp lamp -> LIGHT;
                case ObjectContent.Emitter emitter -> EMITTER;
                case ObjectContent.Bones bones -> ARMATURE;
                case ObjectContent.Empty empty -> GROUP;
            };
        }
    }

    /**
     * What one line shows; a line is only drawn again when one of these changes, not while an object moves.
     *
     * @param shown whether it can be seen: it may be visible itself, but belong to something that is not
     */
    private record Entry(long id, String name, boolean visible, boolean shown, Kind kind) {
    }

    private final Document document;
    private final ObjectActions actions;
    private final TreeItem<Entry> root = new TreeItem<>();
    private final TreeView<Entry> view = new TreeView<>(root);
    private final Map<Long, TreeItem<Entry>> items = new HashMap<>(); // by object id; they know what is unfolded
    private SceneTree tree; // as it is shown
    private List<Long> selected = List.of(); // the same
    private boolean syncing;

    public ObjectTree(Document document, ObjectActions actions) {
        this.document = document;
        this.actions = actions;
        root.setExpanded(true);
        view.setShowRoot(false);
        view.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        view.setCellFactory(tree -> new Line());
        view.setContextMenu(actions.menu());
        view.getSelectionModel().getSelectedItems().addListener((ListChangeListener<TreeItem<Entry>>) change -> {
            if (!syncing) {
                selectInDocument();
            }
        });
        document.addListener(this::refresh);
        refresh();
    }

    public Node node() {
        return view;
    }

    /** The line that was clicked last becomes the active object, wherever it is in the tree. */
    private void selectInDocument() {
        List<Long> ids = new ArrayList<>();
        for (TreeItem<Entry> item : view.getSelectionModel().getSelectedItems()) {
            if (item != null) {
                ids.add(item.getValue().id());
            }
        }
        TreeItem<Entry> last = view.getSelectionModel().getSelectedItem();
        if (last != null && ids.remove(last.getValue().id())) {
            ids.add(last.getValue().id());
        }
        selected = ids; // the tree already shows it
        document.select(ids);
    }

    // ---- Showing the document ---------------------------------------------------------------

    private void refresh() {
        syncing = true;
        if (document.tree() != tree) {
            tree = document.tree();
            Set<Long> there = new HashSet<>();
            fill(root, tree.roots(), there);
            items.keySet().retainAll(there);
        }
        List<Long> wanted = document.selection().stream().map(SceneObject::id).toList();
        if (!wanted.equals(selected)) {
            selected = wanted;
            showSelection();
        }
        syncing = false;
    }

    /** Lines are kept as long as their object is there, so that branches stay folded or unfolded. */
    private void fill(TreeItem<Entry> parent, List<SceneObject> children, Set<Long> there) {
        List<TreeItem<Entry>> lines = new ArrayList<>();
        for (SceneObject object : children) {
            Entry entry = new Entry(object.id(), object.name(), object.visible(), tree.isShown(object),
                    Kind.of(object.content()));
            TreeItem<Entry> item = items.computeIfAbsent(object.id(), id -> new TreeItem<>());
            if (!entry.equals(item.getValue())) {
                item.setValue(entry);
            }
            there.add(object.id());
            lines.add(item);
        }
        if (!lines.equals(parent.getChildren())) {
            List<TreeItem<Entry>> moved = new ArrayList<>(lines);
            moved.removeAll(parent.getChildren());
            moved.stream().filter(item -> item.getParent() != null)
                    .forEach(item -> item.getParent().getChildren().remove(item));
            parent.getChildren().setAll(lines);
            selected = null; // the tree control has selected other lines meanwhile
        }
        for (int i = 0; i < lines.size(); i++) {
            fill(lines.get(i), tree.children(children.get(i).id()), there);
        }
    }

    /** Unfolds what hides the selected objects, and scrolls to the active one. */
    private void showSelection() {
        var selection = view.getSelectionModel();
        selection.clearSelection();
        TreeItem<Entry> active = null;
        for (long id : selected) {
            active = items.get(id);
            for (TreeItem<Entry> above = active.getParent(); above != null; above = above.getParent()) {
                above.setExpanded(true);
            }
            selection.select(active);
        }
        if (active != null) {
            int row = view.getRow(active);
            if (!isOnScreen(row)) {
                view.scrollTo(Math.max(row - 2, 0));
            }
        }
    }

    private boolean isOnScreen(int row) {
        return view.lookupAll(".tree-cell").stream()
                .anyMatch(cell -> cell instanceof TreeCell<?> line && !line.isEmpty() && line.getIndex() == row
                        && line.getBoundsInParent().getMinY() >= 0
                        && line.getBoundsInParent().getMaxY() <= view.getHeight());
    }

    // ---- Lines ------------------------------------------------------------------------------

    /** One line of the tree. */
    private final class Line extends TreeCell<Entry> {
        private final Label kind = new Label();
        private final Label name = new Label();
        private final ToggleButton visible = new ToggleButton();
        private final HBox row = new HBox(6, visible, kind, name);

        Line() {
            row.setAlignment(Pos.CENTER_LEFT);
            kind.getStyleClass().add("kind-badge");
            visible.getStyleClass().add("visibility-toggle");
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            visible.setOnAction(event -> {
                Entry entry = getItem();
                document.find(entry.id()).ifPresent(object -> document.change(object.withVisible(!entry.visible())));
                document.commit(entry.visible() ? "Hide" : "Show");
            });
            // Before the tree sees it: there, a double click also folds or unfolds.
            addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                if (event.getClickCount() == 2 && getItem() != null && isOnName(event)) {
                    rename();
                    event.consume();
                }
            });
            setOnDragDetected(event -> {
                if (getItem() != null && getGraphic() == row) {
                    ClipboardContent content = new ClipboardContent();
                    content.put(OBJECTS, "selection");
                    startDragAndDrop(TransferMode.MOVE).setContent(content);
                    event.consume();
                }
            });
            setOnDragOver(event -> {
                if (canDrop(event)) {
                    event.acceptTransferModes(TransferMode.MOVE);
                    pseudoClassStateChanged(DROP_TARGET, true);
                }
                event.consume();
            });
            setOnDragExited(event -> pseudoClassStateChanged(DROP_TARGET, false));
            setOnDragDropped(event -> {
                if (canDrop(event)) {
                    drop(getItem());
                    event.setDropCompleted(true);
                }
                event.consume();
            });
        }

        private boolean isOnName(MouseEvent event) {
            return row.getBoundsInParent().contains(event.getX(), event.getY())
                    && !visible.getBoundsInParent().contains(row.parentToLocal(event.getX(), event.getY()));
        }

        private boolean canDrop(DragEvent event) {
            Entry target = getItem();
            return event.getDragboard().hasContent(OBJECTS) && document.selection().stream()
                    .noneMatch(object -> target != null && document.tree().isInBranch(target.id(), object));
        }

        @Override
        protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setGraphic(null);
                pseudoClassStateChanged(HIDDEN, false);
                return;
            }
            kind.setText(entry.kind().letter);
            kind.getStyleClass().removeIf(style -> style.startsWith("kind-") && !style.equals("kind-badge"));
            kind.getStyleClass().add("kind-" + entry.kind().name().toLowerCase());
            name.setText(entry.name());
            visible.setSelected(entry.visible());
            visible.setText(entry.visible() ? "◉" : "○");
            pseudoClassStateChanged(HIDDEN, !entry.shown());
            setGraphic(row);
        }

        private void rename() {
            Entry entry = getItem();
            TextField editor = new TextField(entry.name());
            Runnable accept = () -> {
                String text = editor.getText().strip();
                if (!text.isEmpty() && !text.equals(entry.name())) {
                    document.find(entry.id()).ifPresent(object -> document.change(object.withName(text)));
                    document.commit("Rename");
                }
                if (getGraphic() == editor) { // not yet replaced by a refresh
                    setGraphic(row);
                }
            };
            editor.setOnAction(event -> accept.run());
            editor.focusedProperty().addListener((observable, was, focused) -> {
                if (!focused) {
                    accept.run();
                }
            });
            editor.setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ESCAPE) {
                    editor.setText(entry.name());
                    accept.run();
                }
            });
            setGraphic(editor);
            editor.requestFocus();
            editor.selectAll();
        }
    }

    /** @param target the line that the selected objects were dropped on, or {@code null} below the last one */
    private void drop(Entry target) {
        if (target == null) {
            actions.clearParent();
        } else {
            actions.makeChildren(document.selection(), document.find(target.id()).orElseThrow());
            items.get(target.id()).setExpanded(true);
        }
    }
}
