package com.simplerender.ui;

import com.simplerender.importer.ModelImporters;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.viewport.Viewport;
import com.simplerender.ui.widget.StatusBar;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** "Open model…": reads a model file in the background and adds its objects to the scene. */
final class ModelOpener {
    private final ModelImporters importers = new ModelImporters();
    private final Document document;
    private final Viewport viewport;
    private final StatusBar status;
    private final Executor executor;

    ModelOpener(Document document, Viewport viewport, StatusBar status, Executor executor) {
        this.document = document;
        this.viewport = viewport;
        this.status = status;
        this.executor = executor;
    }

    void choose(Window owner) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open model");
        List<String> patterns = importers.supportedExtensions().stream().map(extension -> "*." + extension).toList();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("3D models", patterns));
        File file = chooser.showOpenDialog(owner);
        if (file != null) {
            open(file.toPath());
        }
    }

    /** Returns a future that completes on the JavaFX thread once the objects are in the scene, or loading failed. */
    CompletableFuture<Void> open(Path path) {
        String name = path.getFileName().toString();
        status.show("Loading " + name + "…");
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletableFuture.supplyAsync(() -> standOnFloor(importers.load(path)), executor)
                .whenComplete((objects, error) -> Platform.runLater(() -> {
                    try {
                        if (error != null) {
                            Throwable cause = error instanceof CompletionException ? error.getCause() : error;
                            status.showError("Could not open " + name, cause);
                        } else {
                            add(objects, name);
                        }
                    } finally {
                        done.complete(null);
                    }
                }));
        return done;
    }

    /** Moves a model up or down so that its lowest point touches the floor of the default scene (y = 0). */
    private static List<SceneObject> standOnFloor(List<SceneObject> objects) {
        float lowest = Float.POSITIVE_INFINITY;
        for (SceneObject object : objects) {
            if (object.content() instanceof ObjectContent.Mesh mesh) {
                float[] m = object.modelMatrix();
                float[] p = mesh.mesh().positions();
                for (int i = 0; i < p.length; i += 3) {
                    lowest = Math.min(lowest, m[1] * p[i] + m[5] * p[i + 1] + m[9] * p[i + 2] + m[13]);
                }
            }
        }
        if (!Float.isFinite(lowest)) {
            return objects;
        }
        Vector3f lift = new Vector3f(0.0f, -lowest, 0.0f);
        return objects.stream()
                .map(o -> o.withTransform(o.transform().withPosition(o.transform().position().add(lift))))
                .toList();
    }

    private void add(List<SceneObject> objects, String name) {
        if (objects.isEmpty()) {
            status.show(name + " has nothing to show");
            return;
        }
        document.add(objects);
        document.commit("Open model");
        viewport.frame(objects);
        status.show("Opened " + name + " (" + objects.size() + " object(s))");
    }
}
