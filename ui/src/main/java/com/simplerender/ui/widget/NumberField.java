package com.simplerender.ui.widget;

import com.simplerender.ui.edit.NumberText;
import java.util.OptionalDouble;
import java.util.function.DoubleConsumer;
import javafx.scene.Cursor;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;

/**
 * A number that is changed by dragging sideways over it, or by clicking and typing.
 *
 * <p>{@code onChange} runs for every new value; {@code onDone} once when a drag ends or a typed
 * value is accepted, which is where an undo step ends.
 */
public final class NumberField extends TextField {
    private static final double DRAG_THRESHOLD = 3.0; // pixels, so a click is not a tiny drag

    private final double step;
    private final double min;
    private final double max;
    private final int decimals;
    private DoubleConsumer onChange = value -> { };
    private Runnable onDone = () -> { };
    private double value;
    private double dragStartX;
    private double dragStartValue;
    private boolean dragging;

    /**
     * @param step     change per pixel of dragging; holding Shift makes it ten times finer
     * @param decimals digits shown after the point; 0 for whole numbers
     */
    public NumberField(double step, double min, double max, int decimals) {
        this.step = step;
        this.min = min;
        this.max = max;
        this.decimals = decimals;
        getStyleClass().add("number-field");
        setCursor(Cursor.H_RESIZE);
        setPrefColumnCount(5);
        setMinWidth(40);
        // While the field is not being edited, the mouse drags its value instead of placing a caret.
        addEventFilter(MouseEvent.MOUSE_PRESSED, this::pressed);
        addEventFilter(MouseEvent.MOUSE_DRAGGED, this::dragged);
        addEventFilter(MouseEvent.MOUSE_RELEASED, this::released);
        setOnAction(event -> accept());
        focusedProperty().addListener((observable, was, focused) -> {
            if (focused) {
                setCursor(Cursor.TEXT);
            } else {
                setCursor(Cursor.H_RESIZE);
                accept();
            }
        });
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                showValue(); // forget what was typed
            }
        });
        setValue(0.0);
    }

    public NumberField onChange(DoubleConsumer onChange) {
        this.onChange = onChange;
        return this;
    }

    public NumberField onDone(Runnable onDone) {
        this.onDone = onDone;
        return this;
    }

    /** Shows a value that came from somewhere else. Ignored while the user is working on this field. */
    public void setValue(double newValue) {
        if (!isFocused() && !dragging) {
            value = newValue;
            showValue();
        }
    }

    private void showValue() {
        setText(NumberText.fixed(value, decimals));
    }

    private void pressed(MouseEvent event) {
        if (!isFocused()) {
            dragStartX = event.getScreenX();
            dragStartValue = value;
            dragging = false;
            event.consume();
        }
    }

    private void dragged(MouseEvent event) {
        if (isFocused()) {
            return;
        }
        double distance = event.getScreenX() - dragStartX;
        if (Math.abs(distance) > DRAG_THRESHOLD) {
            dragging = true;
        }
        if (dragging) {
            double fine = event.isShiftDown() ? 0.1 : 1.0;
            change(dragStartValue + distance * step * fine);
        }
        event.consume();
    }

    private void released(MouseEvent event) {
        if (isFocused()) {
            return;
        }
        if (dragging) {
            dragging = false;
            onDone.run();
        } else {
            requestFocus();
            selectAll();
        }
        event.consume();
    }

    /** Takes over what was typed. */
    private void accept() {
        OptionalDouble typed = NumberText.parse(getText());
        if (typed.isPresent() && Math.abs(typed.getAsDouble() - value) > 1e-9) {
            change(typed.getAsDouble());
            onDone.run();
        }
        showValue();
    }

    private void change(double wanted) {
        value = Math.clamp(wanted, min, max);
        if (decimals == 0) {
            value = Math.rint(value);
        }
        showValue();
        onChange.accept(value);
    }
}
