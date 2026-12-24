package com.simplerender.app;

import com.simplerender.engine.Engine;
import com.simplerender.scene.DefaultScene;
import com.simplerender.ui.EditorWindow;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * Creates the parts and connects them: engine and editor window.
 *
 * <p>JavaFX owns the application lifecycle: {@link #start} opens the window, which starts
 * the engine; {@link #stop} (window closed) shuts both down.
 */
public final class SimpleRenderApp extends Application {
    private Engine engine;
    private EditorWindow window;

    @Override
    public void start(Stage stage) {
        LaunchOptions options = LaunchOptions.parse(getParameters().getRaw());
        engine = new Engine(options.engineConfig());
        DefaultScene.setUp(engine.scene(), options.modelPath() == null);
        window = new EditorWindow(engine, options.engineConfig().shaderName());
        // An exported picture is taken with the clock standing still, so that it is always the same.
        window.startAnimationWith(options.clip(), options.time(), options.engineConfig().exportFile() == null);
        window.show(stage, options.projectPath(), options.modelPath());
        if (options.engineConfig().maxFrames() <= 0) { // somebody works with it
            window.startAutosave(stage);
        }
    }

    @Override
    public void stop() {
        if (window != null) {
            window.close();
        }
        if (engine != null) {
            engine.stop();
        }
    }
}
