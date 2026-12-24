package com.simplerender.ui.panel;

import com.simplerender.math.Rgba;
import com.simplerender.math.Vector3f;
import com.simplerender.ui.widget.Colors;
import com.simplerender.ui.widget.NumberField;
import com.simplerender.ui.widget.ValueSlider;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.StringConverter;

/**
 * Builds the rows of a properties panel for one value of type {@code T} (an object, its material,
 * the environment, ...), and keeps them in step with it.
 *
 * <p>Each row says how to read its number from a {@code T} and how to make a changed copy of
 * a {@code T}; values are immutable, so that is all an edit is. {@link #refresh} reads every row
 * again, for when the value was changed by something else (undo, the viewport). {@link #focus}
 * gives a form for a part of the value, such as a material of an object.
 *
 * @param <T> a value that is {@code null} while there is nothing to edit; its rows are hidden then
 */
final class Form<T> {
    /** Makes a copy of a value with one number changed. */
    interface DoubleSetter<T> {
        T apply(T value, double number);
    }

    /** One line of the form: a label and a control. */
    final class Row {
        private final Node node;
        private final Consumer<T> show; // puts the value into the control
        private Predicate<T> visible = value -> true;

        private Row(Node node, Consumer<T> show) {
            this.node = node;
            this.show = show;
            refreshers.add(this::refreshRow);
        }

        /** Only shows the row while {@code condition} holds, for example "this is a spot light". */
        Row showIf(Predicate<T> condition) {
            visible = condition;
            refreshRow();
            return this;
        }

        private void refreshRow() {
            T value = current.get();
            boolean shown = value != null && visible.test(value);
            node.setVisible(shown);
            node.setManaged(shown);
            if (shown) {
                show.accept(value);
            }
        }
    }

    private static final double LABEL_WIDTH = 112;

    private final VBox target;
    private final List<Runnable> refreshers;
    private final Supplier<T> current;
    private final Consumer<T> apply;
    private final Consumer<String> done;

    /**
     * @param current the value now, or {@code null}
     * @param apply   takes an edited copy, live
     * @param done    one undo step ends; gets the name of what was changed
     */
    Form(VBox target, Supplier<T> current, Consumer<T> apply, Consumer<String> done) {
        this(target, new ArrayList<>(), current, apply, done);
    }

    private Form(VBox target, List<Runnable> refreshers, Supplier<T> current, Consumer<T> apply,
            Consumer<String> done) {
        this.target = target;
        this.refreshers = refreshers;
        this.current = current;
        this.apply = apply;
        this.done = done;
    }

    T value() {
        return current.get();
    }

    void set(T edited) {
        apply.accept(edited);
    }

    void done(String name) {
        done.accept(name);
    }

    /** Reads every row again; the value was changed by something else, such as undo. */
    void refresh() {
        new ArrayList<>(refreshers).forEach(Runnable::run);
    }

    // ---- Structure --------------------------------------------------------------------------

    /** A form for a part of the value; its rows go to the same place. */
    <S> Form<S> focus(Function<T, S> get, BiFunction<T, S, T> with) {
        return derive(() -> {
            T whole = current.get();
            return whole == null ? null : get.apply(whole);
        }, part -> apply.accept(with.apply(current.get(), part)), done);
    }

    /** A form for another value, with its own way of reading and changing it, that shares this form's place. */
    <S> Form<S> derive(Supplier<S> value, Consumer<S> change, Consumer<String> finished) {
        return new Form<>(target, refreshers, value, change, finished);
    }

    /** A titled box; its rows go in the returned form. */
    Form<T> section(String title, boolean expanded) {
        TitledPane pane = pane(title, expanded);
        target.getChildren().add(pane);
        return into((VBox) pane.getContent());
    }

    /** As {@link #section(Function, boolean, Predicate, Consumer)}, with a title that never changes. */
    void section(String title, boolean expanded, Predicate<T> shownIf, Consumer<Form<T>> rows) {
        section(value -> title, expanded, shownIf, rows);
    }

    /**
     * A titled box that is only shown while {@code shownIf} holds. Its rows are made when they can be seen for the
     * first time: JavaFX needs much longer to style them than for anything else that happens here.
     *
     * @param title for the present value
     * @param rows  puts the rows into the form that it gets
     */
    void section(Function<T, String> title, boolean expanded, Predicate<T> shownIf, Consumer<Form<T>> rows) {
        TitledPane pane = pane("", expanded);
        boolean[] made = { false };
        Runnable make = () -> {
            if (!made[0] && pane.isExpanded() && pane.isVisible()) {
                made[0] = true;
                int first = refreshers.size();
                rows.accept(into((VBox) pane.getContent()));
                List.copyOf(refreshers.subList(first, refreshers.size())).forEach(Runnable::run);
            }
        };
        pane.expandedProperty().addListener(observable -> make.run());
        node(pane, value -> {
            pane.setText(title.apply(value));
            make.run();
        }).showIf(shownIf);
    }

    private static TitledPane pane(String title, boolean expanded) {
        VBox content = new VBox();
        content.getStyleClass().add("section-content");
        TitledPane pane = new TitledPane(title, content);
        pane.setExpanded(expanded);
        pane.setAnimated(false);
        return pane;
    }

    /** The same form with its rows going to another place. */
    Form<T> into(VBox box) {
        return new Form<>(box, refreshers, current, apply, done);
    }

    /** Runs {@code action} whenever the form is refreshed, for things that are not rows (a title). */
    void onRefresh(Runnable action) {
        refreshers.add(action);
    }

    /** Puts a ready-made node (a sub-section, a button) into the form. */
    Row node(Node node, Consumer<T> show) {
        target.getChildren().add(node);
        return new Row(node, show);
    }

    // ---- Rows -------------------------------------------------------------------------------

    Row number(String label, double step, double min, double max, int decimals, ToDoubleFunction<T> get,
            DoubleSetter<T> with) {
        NumberField field = new NumberField(step, min, max, decimals)
                .onChange(number -> apply.accept(with.apply(current.get(), number)))
                .onDone(() -> done.accept(label));
        return add(label, field, value -> field.setValue(get.applyAsDouble(value)));
    }

    Row slider(String label, double min, double max, ToDoubleFunction<T> get, DoubleSetter<T> with) {
        ValueSlider slider = new ValueSlider(min, max, 2)
                .onChange(number -> apply.accept(with.apply(current.get(), number)))
                .onDone(() -> done.accept(label));
        return add(label, slider, value -> slider.setValue(get.applyAsDouble(value)));
    }

    /** Three numbers in one line, for a position, a rotation or a scale. */
    Row vector(String label, double step, int decimals, Function<T, Vector3f> get,
            BiFunction<T, Vector3f, T> with) {
        return numbers(label, 3, step, decimals,
                value -> {
                    Vector3f vector = get.apply(value);
                    return new double[] { vector.x(), vector.y(), vector.z() };
                },
                (value, n) -> with.apply(value, new Vector3f((float) n[0], (float) n[1], (float) n[2])));
    }

    /** A few numbers in one line, such as the two parts of a tiling. */
    Row numbers(String label, int count, double step, int decimals, Function<T, double[]> get,
            BiFunction<T, double[], T> with) {
        NumberField[] fields = new NumberField[count];
        HBox box = new HBox(4);
        for (int i = 0; i < count; i++) {
            int index = i;
            fields[i] = new NumberField(step, -1e6, 1e6, decimals).onChange(number -> {
                double[] all = get.apply(current.get()).clone();
                all[index] = number;
                apply.accept(with.apply(current.get(), all));
            }).onDone(() -> done.accept(label));
            HBox.setHgrow(fields[i], Priority.ALWAYS);
            fields[i].setPrefWidth(10);
            box.getChildren().add(fields[i]);
        }
        return add(label, box, value -> {
            double[] all = get.apply(value);
            for (int i = 0; i < count; i++) {
                fields[i].setValue(all[i]);
            }
        });
    }

    Row check(String label, Predicate<T> get, BiFunction<T, Boolean, T> with) {
        CheckBox box = new CheckBox();
        box.setOnAction(event -> {
            apply.accept(with.apply(current.get(), box.isSelected()));
            done.accept(label);
        });
        return add(label, box, value -> box.setSelected(get.test(value)));
    }

    /** A colour as the user sees it (sRGB) that is stored as linear. */
    Row color(String label, Function<T, Vector3f> get, BiFunction<T, Vector3f, T> with) {
        ColorPicker picker = picker();
        picker.setOnAction(event -> {
            apply.accept(with.apply(current.get(), Colors.fromUi(picker.getValue())));
            done.accept(label);
        });
        return add(label, picker, value -> picker.setValue(Colors.toUi(get.apply(value))));
    }

    /** Like {@link #color} with opacity. */
    Row colorWithOpacity(String label, Function<T, Rgba> get, BiFunction<T, Rgba, T> with) {
        ColorPicker picker = picker();
        picker.setOnAction(event -> {
            apply.accept(with.apply(current.get(), Colors.rgbaFromUi(picker.getValue())));
            done.accept(label);
        });
        return add(label, picker, value -> picker.setValue(Colors.toUi(get.apply(value))));
    }

    <E> Row choice(String label, List<E> values, Function<T, E> get, BiFunction<T, E, T> with) {
        ComboBox<E> combo = combo(values);
        boolean[] showing = { false };
        combo.valueProperty().addListener((observable, old, chosen) -> {
            if (!showing[0] && chosen != null) {
                apply.accept(with.apply(current.get(), chosen));
                done.accept(label);
            }
        });
        return add(label, combo, value -> {
            showing[0] = true;
            combo.setValue(get.apply(value));
            showing[0] = false;
        });
    }

    Row text(String label, Function<T, String> get, BiFunction<T, String, T> with) {
        TextField field = new TextField();
        Runnable accept = () -> {
            T value = current.get();
            if (value != null && !field.getText().isBlank() && !field.getText().equals(get.apply(value))) {
                apply.accept(with.apply(value, field.getText().strip()));
                done.accept(label);
            }
        };
        field.setOnAction(event -> accept.run());
        field.focusedProperty().addListener((observable, was, focused) -> {
            if (!focused) {
                accept.run();
            }
        });
        return add(label, field, value -> {
            if (!field.isFocused()) {
                field.setText(get.apply(value));
            }
        });
    }

    /** A row with any control; {@code show} puts the value into it. */
    Row add(String label, Node control, Consumer<T> show) {
        Label name = new Label(label);
        name.setMinWidth(LABEL_WIDTH);
        name.setPrefWidth(LABEL_WIDTH);
        HBox.setHgrow(control, Priority.ALWAYS);
        HBox line = new HBox(6, name, control);
        line.getStyleClass().add("form-row");
        target.getChildren().add(line);
        return new Row(line, show);
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private static ColorPicker picker() {
        ColorPicker picker = new ColorPicker(Color.WHITE);
        picker.getStyleClass().add(ColorPicker.STYLE_CLASS_BUTTON);
        picker.setMaxWidth(Double.MAX_VALUE);
        return picker;
    }

    static <E> ComboBox<E> combo(List<E> values) {
        ComboBox<E> combo = new ComboBox<>();
        combo.getItems().addAll(values);
        combo.setMaxWidth(Double.MAX_VALUE);
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(E value) {
                return value == null ? "" : Names.of(value);
            }

            @Override
            public E fromString(String text) {
                return null;
            }
        });
        return combo;
    }
}
