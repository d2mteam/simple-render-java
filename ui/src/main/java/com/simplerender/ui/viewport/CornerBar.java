package com.simplerender.ui.viewport;

import javafx.event.Event;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Rows of buttons in a corner of the picture. */
abstract class CornerBar {
    private final Runnable focusView;
    private final VBox root = new VBox();

    /** @param focusView gives the keys back to the view after a click on a button */
    CornerBar(Runnable focusView) {
        this.focusView = focusView;
        root.getStyleClass().add("edit-bar");
        root.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        // A click between the buttons must not select anything in the picture behind them.
        root.addEventHandler(MouseEvent.MOUSE_PRESSED, Event::consume);
        root.addEventHandler(MouseEvent.MOUSE_DRAGGED, Event::consume);
        root.addEventHandler(MouseEvent.MOUSE_RELEASED, Event::consume);
    }

    Region node() {
        return root;
    }

    protected void addRow(Node row) {
        root.getChildren().add(row);
    }

    protected static HBox row(Node... nodes) {
        HBox row = new HBox(3, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Shows something, or takes it away together with its place. */
    protected static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    protected Button button(String text, String help, Runnable action) {
        return prepare(new Button(text), help, action);
    }

    protected <T extends ButtonBase> T prepare(T button, String help, Runnable action) {
        button.setTooltip(new Tooltip(help));
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> {
            focusView.run();
            action.run();
        });
        return button;
    }
}
