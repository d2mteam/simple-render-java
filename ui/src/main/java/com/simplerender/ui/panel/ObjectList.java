package com.simplerender.ui.panel;

import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import java.util.ArrayList;
import java.util.List;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * The list of objects: a letter for what it is, a switch for its visibility, and its name,
 * which is renamed by double clicking. Its selection is the same as the viewport's.
 */
public final class ObjectList {
    /** What kind of thing an object is, for the letter in front of its name. */
    private enum Kind {
        MESH("M"), LIGHT("L"), EMITTER("E");

        private final String letter;

        Kind(String letter) {
            this.letter = letter;
        }

        static Kind of(ObjectContent content) {
            return switch (content) {
                case ObjectContent.Mesh mesh -> MESH;
                case ObjectContent.Lamp lamp -> LIGHT;
                case ObjectContent.Emitter emitter -> EMITTER;
            };
        }
    }

    /** What one line shows; the list is only rebuilt when one of these changes, not while an object moves. */
    private record Entry(long id, String name, boolean visible, Kind kind) {
    }

    private final Document document;
    private final ObservableList<Entry> entries = FXCollections.observableArrayList();
    private final ListView<Entry> list = new ListView<>(entries);
    private boolean syncing;

    public ObjectList(Document document) {
        this.document = document;
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.setCellFactory(view -> new Line());
        list.getSelectionModel().getSelectedItems().addListener(
                (ListChangeListener<Entry>) change -> {
                    if (!syncing) {
                        document.select(list.getSelectionModel().getSelectedItems().stream().map(Entry::id).toList());
                    }
                });
        document.addListener(this::refresh);
        refresh();
    }

    public Node node() {
        return list;
    }

    /** Makes the list and its selection show what the document has. */
    private void refresh() {
        syncing = true;
        List<Entry> now = new ArrayList<>();
        for (SceneObject object : document.objects()) {
            now.add(new Entry(object.id(), object.name(), object.visible(), Kind.of(object.content())));
        }
        if (!now.equals(entries)) {
            entries.setAll(now);
        }
        var selection = list.getSelectionModel();
        List<Long> wanted = document.selection().stream().map(SceneObject::id).toList();
        List<Long> shown = selection.getSelectedItems().stream().map(Entry::id).toList();
        if (!wanted.equals(shown)) {
            selection.clearSelection();
            for (int i = 0; i < entries.size(); i++) {
                if (wanted.contains(entries.get(i).id())) {
                    selection.select(i);
                }
            }
        }
        syncing = false;
    }

    /** One line of the list. */
    private final class Line extends ListCell<Entry> {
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
            addEventFilter(MouseEvent.MOUSE_CLICKED, event -> {
                if (event.getClickCount() == 2 && getItem() != null && event.getTarget() != visible) {
                    rename();
                }
            });
        }

        @Override
        protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setGraphic(null);
                return;
            }
            kind.setText(entry.kind().letter);
            kind.getStyleClass().removeIf(style -> style.startsWith("kind-"));
            kind.getStyleClass().add("kind-" + entry.kind().name().toLowerCase());
            name.setText(entry.name());
            visible.setSelected(entry.visible());
            visible.setText(entry.visible() ? "◉" : "○");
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
}
