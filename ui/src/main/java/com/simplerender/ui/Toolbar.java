package com.simplerender.ui;

import com.simplerender.engine.Engine;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.viewport.EditorMode;
import com.simplerender.ui.viewport.Viewport;
import java.util.List;
import javafx.beans.property.BooleanProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** The slim bar at the top: file, open, add, undo and redo, view mode, Edit and Pose Mode, node editor, export. */
final class Toolbar {
    private final HBox bar = new HBox(8);

    /**
     * @param fileMenu   the "File" button
     * @param addMenu    the "Add" button; the actions run when the matching button is pressed
     * @param showNodes  whether the node editor is shown; the "Nodes" toggle and other code change it
     */
    Toolbar(Engine engine, Document document, Viewport viewport, String initialShader, Node fileMenu,
            Node addMenu, BooleanProperty showNodes, Runnable open, Runnable undo, Runnable redo, Runnable exportModel,
            Runnable exportPng) {
        bar.getStyleClass().add("toolbar");
        Button openButton = button("Open model…", open);
        Button undoButton = button("Undo", undo);
        Button redoButton = button("Redo", redo);
        document.addListener(() -> {
            undoButton.setDisable(document.undoName().isEmpty());
            redoButton.setDisable(document.redoName().isEmpty());
        });
        undoButton.setDisable(true);
        redoButton.setDisable(true);

        // The scene shader decides how the scene is drawn: lit materials, or a plain debug look.
        List<String> shaders = engine.sceneShaders();
        ComboBox<String> viewMode = new ComboBox<>(FXCollections.observableArrayList(shaders));
        viewMode.setValue(shaders.contains(initialShader) ? initialShader : shaders.get(0));
        viewMode.valueProperty().addListener((observable, old, name) -> engine.requestShader(name));

        ToggleButton editMode = mode(viewport, EditorMode.EDIT, "Edit Mode",
                "Change the shape of the selected mesh, or where the bones of an armature are (Tab)");
        ToggleButton poseMode = mode(viewport, EditorMode.POSE, "Pose Mode",
                "Turn the bones of the selected armature, or of the one that the selected mesh follows (Ctrl+Tab)");

        ToggleButton nodes = new ToggleButton("Nodes");
        nodes.selectedProperty().bindBidirectional(showNodes);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        bar.getChildren().addAll(fileMenu, openButton, addMenu,
                new Separator(Orientation.VERTICAL), undoButton, redoButton,
                new Separator(Orientation.VERTICAL), new Label("View mode"), viewMode,
                new Separator(Orientation.VERTICAL), editMode, poseMode, nodes, spacer,
                button("Export model…", exportModel), button("Export PNG…", exportPng));
    }

    Node node() {
        return bar;
    }

    private static ToggleButton mode(Viewport viewport, EditorMode mode, String text, String help) {
        ToggleButton button = new ToggleButton(text);
        button.setTooltip(new Tooltip(help));
        viewport.modeProperty().addListener((observable, was, now) -> button.setSelected(now == mode));
        button.setOnAction(event -> {
            viewport.focusView();
            viewport.toggleMode(mode);
            button.setSelected(viewport.modeProperty().get() == mode); // it stays off if there is nothing to change
        });
        return button;
    }

    private static Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(event -> action.run());
        return button;
    }
}
