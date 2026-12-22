package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeValue;
import com.simplerender.math.Vector3f;
import com.simplerender.ui.widget.Colors;
import com.simplerender.ui.widget.NumberField;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * The small widgets for the values of a node's inputs and settings: a bar or a number, a colour, a vector.
 * Each one registers a refresher that shows the value again after the graph changed behind its back.
 */
final class ValueWidgets {
    private ValueWidgets() {
    }

    /** A bar when the range is bounded, otherwise a label with a number field. */
    static Node number(String label, float min, float max, Slot slot, List<Runnable> refreshers) {
        if (Float.isFinite(min) && Float.isFinite(max)) {
            BarField bar = new BarField(label, min, max)
                    .onChange(value -> slot.set(new NodeValue.Scalar((float) value)))
                    .onDone(() -> slot.done("Edit " + label));
            refreshers.add(() -> {
                if (slot.get() instanceof NodeValue.Scalar scalar) {
                    bar.setValue(scalar.value());
                }
            });
            HBox.setHgrow(bar, Priority.ALWAYS);
            return bar;
        }
        NumberField field = new NumberField(0.01, min, max, 3)
                .onChange(value -> slot.set(new NodeValue.Scalar((float) value)))
                .onDone(() -> slot.done("Edit " + label));
        field.setPrefWidth(10);
        refreshers.add(() -> {
            if (slot.get() instanceof NodeValue.Scalar scalar) {
                field.setValue(scalar.value());
            }
        });
        return labelled(label, field);
    }

    /** A label with a colour button; the colour is shown as sRGB and stored as linear. */
    static Node color(String label, Slot slot, List<Runnable> refreshers) {
        ColorPicker picker = new ColorPicker();
        picker.getStyleClass().add(ColorPicker.STYLE_CLASS_BUTTON);
        picker.setPrefWidth(10);
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setOnAction(event -> {
            slot.set(new NodeValue.Rgb(Colors.fromUi(picker.getValue())));
            slot.done("Edit " + label);
        });
        refreshers.add(() -> {
            if (slot.get() instanceof NodeValue.Rgb rgb) {
                picker.setValue(Colors.toUi(rgb.color()));
            }
        });
        return labelled(label, picker);
    }

    /** Three number fields side by side. */
    static Node vector(String label, Slot slot, List<Runnable> refreshers) {
        NumberField[] fields = new NumberField[3];
        HBox box = new HBox(3);
        box.getStyleClass().add("node-row");
        for (int i = 0; i < 3; i++) {
            int axis = i;
            fields[i] = new NumberField(0.01, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, 3)
                    .onChange(value -> slot.set(new NodeValue.Xyz(with(slot, axis, (float) value))))
                    .onDone(() -> slot.done("Edit " + label));
            HBox.setHgrow(fields[i], Priority.ALWAYS);
            fields[i].setPrefWidth(10);
            box.getChildren().add(fields[i]);
        }
        refreshers.add(() -> {
            if (slot.get() instanceof NodeValue.Xyz xyz) {
                fields[0].setValue(xyz.vector().x());
                fields[1].setValue(xyz.vector().y());
                fields[2].setValue(xyz.vector().z());
            }
        });
        return box;
    }

    private static Vector3f with(Slot slot, int axis, float value) {
        Vector3f old = ((NodeValue.Xyz) slot.get()).vector();
        return new Vector3f(axis == 0 ? value : old.x(), axis == 1 ? value : old.y(), axis == 2 ? value : old.z());
    }

    private static Node labelled(String label, Node control) {
        Label name = new Label(label);
        name.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(control, Priority.ALWAYS);
        HBox box = new HBox(4, name, control);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }
}
