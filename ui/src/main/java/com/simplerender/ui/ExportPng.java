package com.simplerender.ui;

import com.simplerender.engine.CapturedImage;
import com.simplerender.engine.Engine;
import com.simplerender.trace.TraceSettings;
import com.simplerender.ui.widget.NumberField;
import com.simplerender.ui.widget.SaveDialog;
import com.simplerender.ui.widget.StatusBar;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleConsumer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * "Export PNG…": asks for a size, how to render and a file, then has the engine make the picture and saves it.
 * One picture at a time.
 */
final class ExportPng {
    private record Size(int width, int height) {
    }

    /** @param trace {@code null} to render in real time */
    private record Choice(Size size, TraceSettings trace) {
    }

    private final Engine engine;
    private final StatusBar status;
    private final Executor executor;
    // Remembered for the next picture.
    private boolean pathTracing;
    private int samples = 64;
    private boolean denoise = true;
    private boolean busy;

    ExportPng(Engine engine, StatusBar status, Executor executor) {
        this.engine = engine;
        this.status = status;
        this.executor = executor;
    }

    /** @param viewWidth the size of the picture on screen, for "Current view" */
    void run(Window owner, int viewWidth, int viewHeight) {
        if (busy) {
            status.show("A picture is still being exported. Wait for it, or cancel it here.");
            return;
        }
        ask(viewWidth, viewHeight).ifPresent(choice -> {
            try {
                Engine.checkPictureSize(choice.size().width(), choice.size().height());
            } catch (IllegalArgumentException e) {
                status.showError("Could not export", e);
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Export PNG");
            chooser.setInitialFileName("render.png");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image", "*.png"));
            SaveDialog.show(chooser, owner, ".png").ifPresent(file -> export(choice, file));
        });
    }

    private Optional<Choice> ask(int viewWidth, int viewHeight) {
        ToggleGroup group = new ToggleGroup();
        Size[] presets = { new Size(viewWidth, viewHeight), new Size(1920, 1080), new Size(3840, 2160), null };
        String[] names = { "Current view (" + viewWidth + " x " + viewHeight + ")", "Full HD (1920 x 1080)",
            "4K (3840 x 2160)", "Custom" };
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.setPadding(new Insets(12));
        RadioButton[] choices = new RadioButton[presets.length];
        for (int i = 0; i < presets.length; i++) {
            choices[i] = new RadioButton(names[i]);
            choices[i].setToggleGroup(group);
            grid.add(choices[i], 0, i, 3, 1);
        }
        choices[1].setSelected(true);
        NumberField width = new NumberField(4, 1, Engine.MAX_CAPTURE_SIZE, 0);
        NumberField height = new NumberField(4, 1, Engine.MAX_CAPTURE_SIZE, 0);
        width.setValue(1920);
        height.setValue(1080);
        grid.add(width, 0, presets.length);
        grid.add(new Label("x"), 1, presets.length);
        grid.add(height, 2, presets.length);
        width.setOnMouseClicked(event -> choices[3].setSelected(true));
        height.setOnMouseClicked(event -> choices[3].setSelected(true));

        RadioButton realTime = new RadioButton("Real time");
        RadioButton traced = new RadioButton("Path tracing");
        traced.setTooltip(new Tooltip("True soft shadows, reflections, indirect light and refraction. Much slower."));
        ToggleGroup method = new ToggleGroup();
        realTime.setToggleGroup(method);
        traced.setToggleGroup(method);
        method.selectToggle(pathTracing ? traced : realTime);
        ComboBox<Integer> sampleChoice = new ComboBox<>();
        sampleChoice.getItems().addAll(16, 64, 256, 1024);
        sampleChoice.setValue(samples);
        sampleChoice.setTooltip(new Tooltip("Paths per pixel: four times as many take four times as long and halve "
                + "the noise"));
        CheckBox denoiseBox = new CheckBox("Denoise");
        denoiseBox.setSelected(denoise);
        denoiseBox.setTooltip(new Tooltip("Smooth the noise that is left"));
        sampleChoice.disableProperty().bind(traced.selectedProperty().not());
        denoiseBox.disableProperty().bind(traced.selectedProperty().not());
        HBox tracing = new HBox(8, new Label("Samples"), sampleChoice, denoiseBox);
        tracing.setAlignment(Pos.CENTER_LEFT);
        VBox options = new VBox(8, new Label("Rendering"), realTime, traced, tracing);
        grid.add(options, 0, presets.length + 1, 3, 1);
        GridPane.setMargin(options, new Insets(10, 0, 0, 0));

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Export PNG");
        dialog.setHeaderText("Size of the picture");
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return Optional.empty();
        }
        pathTracing = traced.isSelected();
        samples = sampleChoice.getValue();
        denoise = denoiseBox.isSelected();
        for (int i = 0; i < presets.length; i++) {
            if (choices[i].isSelected()) {
                Size size = presets[i] != null ? presets[i]
                        : new Size(Integer.parseInt(width.getText()), Integer.parseInt(height.getText()));
                return Optional.of(new Choice(size, pathTracing ? new TraceSettings(samples, denoise) : null));
            }
        }
        return Optional.empty();
    }

    private void export(Choice choice, Path file) {
        Size size = choice.size();
        String task = (choice.trace() == null ? "Rendering " : "Path tracing ") + size.width() + " x " + size.height();
        status.show(task + "…");
        CompletableFuture<CapturedImage> picture = choice.trace() == null
                ? engine.capture(size.width(), size.height())
                : engine.trace(size.width(), size.height(), choice.trace(), progress(task));
        busy = true;
        if (choice.trace() != null) {
            status.showCancel(() -> picture.cancel(false));
        }
        picture.thenAcceptAsync(image -> {
                    try {
                        image.savePng(file);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }, executor)
                .whenComplete((nothing, error) -> Platform.runLater(() -> {
                    busy = false;
                    Throwable cause = error != null && error.getCause() != null ? error.getCause() : error;
                    if (cause instanceof CancellationException) {
                        status.show("Export cancelled");
                    } else if (cause instanceof OutOfMemoryError) {
                        status.showError("Not enough memory for this size; choose a smaller one", cause);
                    } else if (cause != null) {
                        status.showError("Could not export " + file.getFileName(), cause);
                    } else {
                        status.show("Saved " + file);
                    }
                }));
        picture.whenComplete((image, error) -> Platform.runLater(() -> status.showCancel(null)));
    }

    /** Shows how far the tracing is and about how long it will still take. Called from the threads of the tracer. */
    private DoubleConsumer progress(String task) {
        long start = System.nanoTime();
        AtomicInteger shown = new AtomicInteger(-1);
        return part -> {
            int tenths = (int) (part * 1000);
            double seconds = (System.nanoTime() - start) * 1e-9;
            int now = (int) (seconds * 2); // the line changes twice a second at most
            if (now != shown.getAndSet(now) && tenths < 1000) {
                long left = Math.round(seconds / Math.max(part, 1e-3) * (1 - part));
                String time = left >= 90 ? (left + 30) / 60 + " min" : left + " s";
                Platform.runLater(() -> {
                    if (busy) {
                        String rest = seconds > 2 ? ", about " + time + " left" : "";
                        status.show(task + ": " + tenths / 10 + " %" + rest);
                    }
                });
            }
        };
    }
}
