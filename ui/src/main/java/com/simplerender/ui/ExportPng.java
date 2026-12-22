package com.simplerender.ui;

import com.simplerender.engine.Engine;
import com.simplerender.ui.widget.NumberField;
import com.simplerender.ui.widget.StatusBar;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** "Export PNG…": asks for a size and a file, then has the engine render the picture and saves it. */
final class ExportPng {
    private record Size(int width, int height) {
    }

    private final Engine engine;
    private final StatusBar status;
    private final Executor executor;

    ExportPng(Engine engine, StatusBar status, Executor executor) {
        this.engine = engine;
        this.status = status;
        this.executor = executor;
    }

    /** @param viewWidth the size of the picture on screen, for "Current view" */
    void run(Window owner, int viewWidth, int viewHeight) {
        askSize(viewWidth, viewHeight).ifPresent(size -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Export PNG");
            chooser.setInitialFileName("render.png");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image", "*.png"));
            File file = chooser.showSaveDialog(owner);
            if (file != null) {
                export(size, file.getName().toLowerCase().endsWith(".png") ? file.toPath()
                        : file.toPath().resolveSibling(file.getName() + ".png"));
            }
        });
    }

    private Optional<Size> askSize(int viewWidth, int viewHeight) {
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

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Export PNG");
        dialog.setHeaderText("Size of the picture");
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return Optional.empty();
        }
        for (int i = 0; i < presets.length; i++) {
            if (choices[i].isSelected()) {
                return Optional.of(presets[i] != null ? presets[i]
                        : new Size(Integer.parseInt(width.getText()), Integer.parseInt(height.getText())));
            }
        }
        return Optional.empty();
    }

    private void export(Size size, Path file) {
        status.show("Rendering " + size.width() + " x " + size.height() + "…");
        try {
            engine.capture(size.width(), size.height())
                    .thenAcceptAsync(image -> {
                        try {
                            image.savePng(file);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }, executor)
                    .whenComplete((nothing, error) -> Platform.runLater(() -> {
                        if (error != null) {
                            status.showError("Could not export " + file.getFileName(),
                                    error.getCause() != null ? error.getCause() : error);
                        } else {
                            status.show("Saved " + file);
                        }
                    }));
        } catch (IllegalArgumentException e) {
            status.showError("Could not export", e);
        }
    }
}
