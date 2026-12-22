package com.simplerender.ui.nodes;

import com.simplerender.ui.edit.NumberText;
import java.util.OptionalDouble;
import java.util.function.DoubleConsumer;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * Blender's number field: a bar filled up to the value, with the name on the left and the number on the
 * right. Drag to change it (Shift for fine steps), click to type. Same callbacks as the properties panel's
 * number field: {@code onChange} for every value, {@code onDone} when a drag or an entry ends.
 */
final class BarField extends StackPane {
    private static final double DRAG_THRESHOLD = 3.0;

    private final Region fill = new Region();
    private final Label value = new Label();
    private final TextField editor = new TextField();
    private final double min;
    private final double max;
    private double current;
    private double pressX;
    private double pressValue;
    private boolean dragging;
    private DoubleConsumer onChange = number -> { };
    private Runnable onDone = () -> { };

    BarField(String name, double min, double max) {
        this.min = min;
        this.max = max;
        getStyleClass().addAll("bar-field", "node-widget");
        fill.getStyleClass().add("bar-fill");
        fill.setManaged(false);
        Label label = new Label(name);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox texts = new HBox(label, spacer, value);
        texts.setMouseTransparent(true);
        texts.setAlignment(Pos.CENTER_LEFT);
        editor.getStyleClass().add("bar-editor");
        editor.setVisible(false);
        getChildren().addAll(fill, texts, editor);
        setCursor(Cursor.H_RESIZE);
        setOnMousePressed(this::pressed);
        setOnMouseDragged(this::dragged);
        setOnMouseReleased(this::released);
        editor.setOnAction(event -> finishEditing(true));
        editor.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                finishEditing(false);
            }
        });
        editor.focusedProperty().addListener((observable, was, focused) -> {
            if (!focused && editor.isVisible()) {
                finishEditing(true);
            }
        });
        show(0);
    }

    BarField onChange(DoubleConsumer onChange) {
        this.onChange = onChange;
        return this;
    }

    BarField onDone(Runnable onDone) {
        this.onDone = onDone;
        return this;
    }

    /** Shows a value that came from somewhere else; ignored while this field is being worked on. */
    void setValue(double newValue) {
        if (!dragging && !editor.isVisible()) {
            show(newValue);
        }
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        double share = Math.clamp((current - min) / (max - min), 0.0, 1.0);
        fill.resizeRelocate(0, 0, getWidth() * share, getHeight());
    }

    private void show(double number) {
        current = number;
        value.setText(NumberText.fixed(number, 3));
        requestLayout();
    }

    private void pressed(MouseEvent event) {
        pressX = event.getScreenX();
        pressValue = current;
        dragging = false;
        event.consume();
    }

    private void dragged(MouseEvent event) {
        double distance = event.getScreenX() - pressX;
        dragging |= Math.abs(distance) > DRAG_THRESHOLD;
        if (dragging) {
            double range = (max - min) * (event.isShiftDown() ? 0.1 : 1.0) / Math.max(1.0, getWidth());
            change(pressValue + distance * range);
        }
        event.consume();
    }

    private void released(MouseEvent event) {
        if (dragging) {
            dragging = false;
            onDone.run();
        } else {
            editor.setText(NumberText.exact(current));
            editor.setVisible(true);
            editor.requestFocus();
            editor.selectAll();
        }
        event.consume();
    }

    private void finishEditing(boolean accept) {
        editor.setVisible(false);
        OptionalDouble typed = NumberText.parse(editor.getText());
        if (accept && typed.isPresent() && Math.abs(typed.getAsDouble() - current) > 1e-9) {
            change(typed.getAsDouble());
            onDone.run();
        }
    }

    private void change(double wanted) {
        show(Math.clamp(wanted, min, max));
        onChange.accept(current);
    }
}
