package com.simplerender.ui;

import com.simplerender.scene.SceneObject;
import java.nio.file.Path;
import java.util.List;

/**
 * How the editor opens model files. The {@code app} module connects this to the importer
 * plugins, so the UI does not know that plugins exist.
 */
public interface ModelLoader {

    /** File extensions (without the dot) that can be loaded, e.g. {@code obj}. */
    List<String> supportedExtensions();

    /** Reads a model file into scene objects. Blocks, so the editor calls it on a background thread. */
    List<SceneObject> load(Path file);
}
