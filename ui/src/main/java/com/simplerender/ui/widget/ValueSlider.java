package com.simplerender.ui.widget;

import java.util.function.DoubleConsumer;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/** A slider with the value next to it, which can also be dragged or typed. Same callbacks as {@link NumberField}. */
public final class ValueSlider extends HBox {
    private final Slider slider;
    private final NumberField field;
    private boolean updating;
    private DoubleConsumer onChange = value -> { };
    private Runnable onDone = () -> { };

    public ValueSlider(double min, double max, int decimals) {
        slider = new Slider(min, max, min);
        field = new NumberField((max - min) / 200.0, min, max, decimals);
        field.setPrefColumnCount(4);
        field.onChange(value -> {
            set(slider, value);
            onChange.accept(value);
        }).onDone(() -> onDone.run());
        slider.valueProperty().addListener((observable, old, value) -> {
            if (!updating) {
                field.setValue(value.doubleValue());
                onChange.accept(value.doubleValue());
            }
        });
        // One drag, or one press of an arrow key, is one undo step.
        slider.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> onDone.run());
        slider.addEventHandler(KeyEvent.KEY_RELEASED, event -> onDone.run());
        HBox.setHgrow(slider, Priority.ALWAYS);
        setSpacing(6);
        getChildren().addAll(slider, field);
    }

    public ValueSlider onChange(DoubleConsumer onChange) {
        this.onChange = onChange;
        return this;
    }

    public ValueSlider onDone(Runnable onDone) {
        this.onDone = onDone;
        return this;
    }

    /** Shows a value that came from somewhere else. */
    public void setValue(double value) {
        if (!slider.isPressed()) {
            set(slider, value);
        }
        field.setValue(value);
    }

    private void set(Slider target, double value) {
        updating = true;
        target.setValue(value);
        updating = false;
    }
}
