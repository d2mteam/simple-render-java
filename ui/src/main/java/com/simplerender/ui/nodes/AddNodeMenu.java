package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeCategory;
import com.simplerender.asset.node.NodeType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Window;

/** The menu of Shift+A: every node type grouped by category, with a search field. Enter adds the first match. */
final class AddNodeMenu {
    private final Popup popup = new Popup();
    private final TextField search = new TextField();
    private final VBox list = new VBox();
    private final Consumer<NodeType> onChoose;
    private List<NodeType> matches = List.of();

    AddNodeMenu(Consumer<NodeType> onChoose) {
        this.onChoose = onChoose;
        search.setPromptText("Search…");
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(220, 360);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox box = new VBox(4, search, scroll);
        box.getStyleClass().add("add-node-menu");
        popup.getContent().add(box);
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        search.textProperty().addListener((observable, old, text) -> fill(text));
        search.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && !matches.isEmpty()) {
                choose(matches.getFirst());
            }
        });
    }

    void show(Window owner, double screenX, double screenY) {
        search.clear();
        fill("");
        popup.show(owner, screenX, screenY);
        Platform.runLater(search::requestFocus);
    }

    private void fill(String text) {
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        list.getChildren().clear();
        List<NodeType> all = new ArrayList<>();
        for (NodeCategory category : NodeCategory.values()) {
            List<NodeType> found = Arrays.stream(NodeType.values())
                    .filter(type -> type.category() == category)
                    .filter(type -> type.label().toLowerCase(Locale.ROOT).contains(wanted)).toList();
            if (!found.isEmpty()) {
                Label title = new Label(category.label());
                title.getStyleClass().add("add-node-category");
                list.getChildren().add(title);
                for (NodeType type : found) {
                    Button item = new Button(type.label());
                    item.getStyleClass().add("add-node-item");
                    item.setMaxWidth(Double.MAX_VALUE);
                    item.setOnAction(event -> choose(type));
                    if (all.isEmpty() && !wanted.isEmpty()) {
                        item.getStyleClass().add("first-match");
                    }
                    all.add(type);
                    list.getChildren().add(item);
                }
            }
        }
        matches = all;
    }

    private void choose(NodeType type) {
        popup.hide();
        onChoose.accept(type);
    }
}
