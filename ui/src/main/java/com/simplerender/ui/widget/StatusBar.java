package com.simplerender.ui.widget;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The line at the bottom: the latest message on the left, the keys that work right now on the right. */
public final class StatusBar extends HBox {
    private static final Logger logger = LoggerFactory.getLogger(StatusBar.class);

    private final Label message = new Label();
    private final Label hints = new Label();
    private final Button cancel = new Button("Cancel");

    public StatusBar() {
        getStyleClass().add("status-bar");
        hints.getStyleClass().add("hints");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        showCancel(null);
        cancel.setFocusTraversable(false);
        HBox.setMargin(cancel, new Insets(0, 0, 0, 8));
        getChildren().addAll(message, cancel, spacer, hints);
    }

    /** Offers a button that stops a long task, or takes it away again if {@code action} is {@code null}. */
    public void showCancel(Runnable action) {
        cancel.setVisible(action != null);
        cancel.setManaged(action != null);
        cancel.setOnAction(action == null ? null : event -> action.run());
    }

    public void show(String text) {
        message.getStyleClass().remove("error");
        message.setText(text);
    }

    /** Shows and logs a failure. Call on the JavaFX thread. */
    public void showError(String text, Throwable cause) {
        logger.error(text, cause);
        show(text + (cause == null || cause.getMessage() == null ? "" : ": " + cause.getMessage()));
        message.getStyleClass().add("error");
    }

    public void showHints(String text) {
        hints.setText(text);
    }
}
