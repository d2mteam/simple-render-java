package com.simplerender.ui;

import com.simplerender.engine.Engine;
import com.simplerender.engine.EngineHost;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.InputState;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.ViewMode;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.nodes.NodeEditor;
import com.simplerender.ui.panel.ObjectActions;
import com.simplerender.ui.panel.ObjectTree;
import com.simplerender.ui.panel.PropertiesPanel;
import com.simplerender.ui.viewport.Viewport;
import com.simplerender.ui.widget.StatusBar;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;

/**
 * The editor window: toolbar on top, the viewport in the middle (with the node editor below it when "Nodes"
 * is on), the object tree and the properties on the right, the status line at the bottom.
 *
 * <p>The window and the {@link Engine} only meet through {@link EngineHost} (engine to UI)
 * and the engine's request methods (UI to engine).
 */
public final class EditorWindow {
    private final Engine engine;
    private final Document document;
    private final StatusBar status = new StatusBar();
    private final Viewport viewport;
    private final ModelOpener opener;
    private final ProjectFiles projects;
    private final Autosave autosave;
    private final ExecutorService background = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "editor-background");
        thread.setDaemon(true);
        return thread;
    });
    private final Shortcuts shortcuts;
    private final AddMenu addMenu;
    private final ExportModel exportModel;
    private final ExportPng exportPng;
    private final ObjectTree objectTree;
    private final PropertiesPanel properties;
    private final NodeEditor nodeEditor;
    private final BooleanProperty showNodes = new SimpleBooleanProperty(false);
    private final Timeline timeline;
    private PostProcessSettings sentPostProcess;
    private CompletableFuture<Void> loaded = CompletableFuture.completedFuture(null); // the files at the start
    private String startClip;
    private double startTime;
    private boolean startPlaying;

    /** @param viewMode how the engine draws the scene at first */
    public EditorWindow(Engine engine, ViewMode viewMode) {
        this.engine = engine;
        document = new Document(engine.scene());
        viewport = new Viewport(document, status, viewMode, engine::requestViewMode);
        opener = new ModelOpener(document, viewport, status, background);
        nodeEditor = new NodeEditor(document, background, status);
        projects = new ProjectFiles(document, viewport, status, background);
        autosave = new Autosave(document, projects, viewport, status, background);
        timeline = new Timeline(document);
        ObjectActions objectActions = new ObjectActions(document, status);
        shortcuts = new Shortcuts(document, viewport, status, nodeEditor, projects, timeline, objectActions);
        addMenu = new AddMenu(document);
        exportModel = new ExportModel(document, status, background);
        exportPng = new ExportPng(engine, status, background);
        objectTree = new ObjectTree(document, objectActions);
        properties = new PropertiesPanel(document, background, status, () -> showNodes.set(true));
        resizeEngineWith(viewport.node());
    }

    /**
     * What the command line says about animations; call before {@link #show}.
     *
     * @param clip name or number of the clip of the model, or {@code null}
     * @param time seconds on the clock
     * @param play whether the model, if it has clips, starts to play
     */
    public void startAnimationWith(String clip, double time, boolean play) {
        startClip = clip;
        startTime = time;
        startPlaying = play;
    }

    /** Shows the window and starts the engine. The files that are not {@code null} are loaded first. */
    public void show(Stage stage, Path projectPath, Path modelPath) {
        Toolbar toolbar = new Toolbar(document, viewport, projects.menu(), addMenu.node(), showNodes,
                () -> opener.choose(stage), shortcuts::undo, shortcuts::redo,
                () -> exportModel.run(stage),
                () -> exportPng.run(stage, (int) viewport.node().getWidth(), (int) viewport.node().getHeight()));

        SplitPane side = new SplitPane(objectTree.node(), properties.node());
        side.setOrientation(javafx.geometry.Orientation.VERTICAL);
        side.setDividerPositions(0.25);
        side.setPrefWidth(360);
        side.setMinWidth(300);
        // The node editor sits below the viewport, like Blender's Shader Editor, while "Nodes" is on.
        viewport.node().setMinSize(0, 0); // gives way to the timeline below it
        SplitPane main = new SplitPane(new BorderPane(viewport.node(), null, null, timeline.node(), null));
        main.setOrientation(javafx.geometry.Orientation.VERTICAL);
        showNodes.addListener((observable, was, shown) -> {
            if (shown && !main.getItems().contains(nodeEditor.node())) {
                main.getItems().add(nodeEditor.node());
                main.setDividerPositions(0.62);
            } else if (!shown) {
                main.getItems().remove(nodeEditor.node());
            }
        });
        SplitPane center = new SplitPane(main, side);
        center.setDividerPositions(0.74);
        SplitPane.setResizableWithParent(side, false);

        BorderPane root = new BorderPane(center);
        root.setTop(toolbar.node());
        root.setBottom(status);
        Scene scene = new Scene(root, 1440, 820);
        scene.getStylesheets().add(getClass().getResource("editor.css").toExternalForm());
        shortcuts.install(scene);
        // No release event arrives for a key or button that is let go in another window.
        stage.focusedProperty().addListener((observable, was, focused) -> {
            if (!focused) {
                viewport.releaseAll();
            }
        });
        projects.attach(stage);
        stage.setScene(scene);
        stage.show();

        engine.requestPostProcessSettings(document.postProcess());
        sentPostProcess = document.postProcess();
        document.addListener(this::sendPostProcessSettings);
        engine.scene().setAnimationTime(startTime);
        if (projectPath == null && modelPath == null) {
            status.show("Ready. Add something from the Add menu, or open a model.");
        } else {
            if (projectPath != null) {
                loaded = projects.open(projectPath).thenRun(() -> engine.scene().setAnimationTime(startTime));
            }
            if (modelPath != null) {
                loaded = loaded.thenCompose(nothing -> opener.openAtStart(modelPath, startClip, startPlaying));
            }
            engine.countFramesAfter(loaded);
        }
        engine.start(new EngineHost() {
            @Override
            public InputState pollInput() {
                return viewport.pollInput();
            }

            @Override
            public void onFrame(ByteBuffer bgraPixels, int width, int height, CameraSnapshot camera) {
                viewport.onFrame(bgraPixels, width, height, camera);
            }

            @Override
            public void engineStopped(Throwable error) {
                Platform.runLater(() -> onEngineStopped(error));
            }
        });

        viewport.focusView();
    }

    /** Protects unsaved changes against a crash, see {@link Autosave}. Call after {@link #show}. */
    public void startAutosave(Stage stage) {
        loaded.thenRun(() -> Platform.runLater(() -> autosave.start(stage)));
    }

    /** Stops background work. The caller stops the engine. */
    public void close() {
        projects.finishWriting();
        autosave.stop();
        background.shutdownNow();
    }

    /** The engine only gets the render settings when they changed. */
    private void sendPostProcessSettings() {
        if (document.postProcess() != sentPostProcess) {
            sentPostProcess = document.postProcess();
            engine.requestPostProcessSettings(sentPostProcess);
        }
    }

    /** Keeps the engine's render size equal to the view's size. */
    private void resizeEngineWith(Region view) {
        InvalidationListener resize = observable -> engine.requestResize(
                (int) Math.max(1, Math.round(view.getWidth())),
                (int) Math.max(1, Math.round(view.getHeight())));
        view.widthProperty().addListener(resize);
        view.heightProperty().addListener(resize);
    }

    /** The render loop ended on its own: either --max-frames was reached or it crashed. */
    private void onEngineStopped(Throwable error) {
        if (error != null) {
            autosave.copy(); // who knows what else will fail
            Alert alert = new Alert(Alert.AlertType.ERROR, String.valueOf(error));
            alert.setHeaderText("The render engine stopped");
            alert.showAndWait();
        }
        projects.unlessUnsaved(Platform::exit);
    }
}
