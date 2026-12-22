package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeValue.Ramp;
import com.simplerender.math.Vector3f;
import com.simplerender.ui.widget.Colors;
import com.simplerender.ui.widget.NumberField;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The widget of a Color Ramp node: the gradient with its stops, + and - buttons, colour and position of a stop. */
final class RampEditor extends VBox {
    private final Slot slot;
    private final RampBar bar;
    private final NumberField position = new NumberField(0.002, 0, 1, 3);
    private final ColorPicker color = new ColorPicker();
    private final ComboBox<String> interpolation = new ComboBox<>();
    private final Button add = new Button("+");
    private final Button remove = new Button("−");
    private int selected;
    private boolean showing;

    RampEditor(Slot slot, List<Runnable> refreshers) {
        super(4);
        this.slot = slot;
        bar = new RampBar(index -> {
            selected = index;
            show();
        }, this::moveStop, () -> slot.done("Edit ramp"));
        color.getStyleClass().add(ColorPicker.STYLE_CLASS_BUTTON);
        color.setPrefWidth(60);
        color.setOnAction(event -> {
            if (!showing) {
                replaceSelected(stop -> new Ramp.Stop(stop.position(), Colors.fromUi(color.getValue()), stop.alpha()));
                slot.done("Edit ramp");
            }
        });
        position.setPrefWidth(10);
        position.onChange(value -> moveStop(selected, value)).onDone(() -> slot.done("Edit ramp"));
        HBox.setHgrow(position, Priority.ALWAYS);
        add.setOnAction(event -> addStop());
        remove.setOnAction(event -> removeStop());
        interpolation.getItems().addAll(Ramp.INTERPOLATIONS);
        interpolation.setMaxWidth(Double.MAX_VALUE);
        interpolation.valueProperty().addListener((observable, old, chosen) -> {
            if (!showing && chosen != null) {
                put(new Ramp(ramp().stops(), chosen), ramp().stops().get(selected));
                slot.done("Edit ramp");
            }
        });
        HBox line = new HBox(3, add, remove, position, color);
        line.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(bar, line, interpolation);
        refreshers.add(this::show);
    }

    private Ramp ramp() {
        return (Ramp) slot.get();
    }

    /** Puts the ramp of the node into every part of the widget. */
    private void show() {
        Ramp ramp = ramp();
        if (ramp == null) {
            return;
        }
        selected = Math.min(selected, ramp.stops().size() - 1);
        Ramp.Stop stop = ramp.stops().get(selected);
        showing = true;
        bar.show(ramp, selected);
        position.setValue(stop.position());
        color.setValue(Colors.toUi(stop.color()));
        interpolation.setValue(ramp.interpolation());
        showing = false;
        add.setDisable(ramp.stops().size() >= Ramp.MAX_STOPS);
        remove.setDisable(ramp.stops().size() <= 1);
    }

    /** Moves a stop; returns where it is in the sorted list afterwards. */
    private int moveStop(int index, double newPosition) {
        selected = index;
        replaceSelected(stop -> new Ramp.Stop((float) newPosition, stop.color(), stop.alpha()));
        return selected;
    }

    private void replaceSelected(java.util.function.UnaryOperator<Ramp.Stop> change) {
        Ramp ramp = ramp();
        List<Ramp.Stop> stops = new ArrayList<>(ramp.stops());
        Ramp.Stop changed = change.apply(stops.get(selected));
        stops.set(selected, changed);
        put(new Ramp(stops, ramp.interpolation()), changed);
    }

    /** A new stop halfway between the selected one and its neighbour, with the colour the ramp has there. */
    private void addStop() {
        Ramp ramp = ramp();
        List<Ramp.Stop> stops = new ArrayList<>(ramp.stops());
        Ramp.Stop current = stops.get(selected);
        float other = selected + 1 < stops.size() ? stops.get(selected + 1).position()
                : selected > 0 ? stops.get(selected - 1).position() : current.position() < 0.5f ? 1 : 0;
        float middle = (current.position() + other) / 2;
        Vector3f colour = RampBar.sample(ramp, middle);
        Ramp.Stop added = new Ramp.Stop(middle, colour, current.alpha());
        stops.add(added);
        put(new Ramp(stops, ramp.interpolation()), added);
        slot.done("Add ramp stop");
    }

    private void removeStop() {
        Ramp ramp = ramp();
        List<Ramp.Stop> stops = new ArrayList<>(ramp.stops());
        stops.remove(selected);
        selected = Math.max(0, selected - 1);
        slot.set(new Ramp(stops, ramp.interpolation()));
        slot.done("Remove ramp stop");
    }

    /** Stores the ramp and keeps {@code stop} selected, wherever sorting puts it. */
    private void put(Ramp ramp, Ramp.Stop stop) {
        selected = Math.max(0, ramp.stops().indexOf(stop));
        slot.set(ramp);
    }
}
