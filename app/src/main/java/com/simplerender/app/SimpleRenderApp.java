package com.simplerender.app;

import com.simplerender.engine.Engine;
import com.simplerender.plugin.host.ModelImportService;
import com.simplerender.scene.DefaultScene;
import com.simplerender.ui.EditorWindow;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * Creates the parts and connects them: engine, importer plugins and editor window.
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
        ModelImportService importers = ModelImportService.createDefault();
        importers.loadPlugins();

        engine = new Engine(options.engineConfig());
        DefaultScene.setUp(engine.scene(), options.modelPath() == null);
        window = new EditorWindow(engine, new PluginModelLoader(importers), options.engineConfig().shaderName());
        window.show(stage, options.modelPath());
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
