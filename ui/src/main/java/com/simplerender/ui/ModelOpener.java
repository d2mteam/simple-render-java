package com.simplerender.ui;

import com.simplerender.importer.ModelImporters;
import com.simplerender.scene.BoundingSphere;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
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

    /**
     * Like {@link #open}, for the model given on the command line, which is not an unsaved change.
     *
     * @param clip name or number of its animation, or {@code null}
     * @param play whether it starts to play; not for an exported picture, which shows the time that was given
     */
    CompletableFuture<Void> openAtStart(Path path, String clip, boolean play) {
        return open(path, clip, play, true);
    }

    /** Returns a future that completes on the JavaFX thread once the objects are in the scene, or loading failed. */
    CompletableFuture<Void> open(Path path) {
        return open(path, null, true, false);
    }

    private CompletableFuture<Void> open(Path path, String clip, boolean play, boolean atStart) {
        String name = path.getFileName().toString();
        status.show("Loading " + name + "…");
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletableFuture.supplyAsync(() -> load(path, clip), executor)
                .whenComplete((model, error) -> Platform.runLater(() -> {
                    try {
                        if (error != null) {
                            Throwable cause = error instanceof CompletionException ? error.getCause() : error;
                            status.showError("Could not open " + name, cause);
                        } else {
                            boolean unchanged = !document.isModified();
                            add(model, name, play, atStart);
                            if (atStart && unchanged) {
                                document.markSaved(document.state());
                            }
                        }
                    } finally {
                        done.complete(null);
                    }
                }));
        return done;
    }

    /** A model and the space that it takes, or {@code null} if it is empty. */
    private record Model(List<SceneObject> objects, BoundingSphere area) {
    }

    private Model load(Path path, String clip) {
        List<SceneObject> objects = importers.load(path, clip);
        return new Model(objects,
                objects.isEmpty() ? null : BoundingSphere.ofMovement(new SceneTree(objects).placed()));
    }

    private void add(Model model, String name, boolean play, boolean atStart) {
        List<SceneObject> objects = model.objects();
        if (objects.isEmpty()) {
            status.show(name + " has nothing to show");
            return;
        }
        boolean others = document.objects().stream().anyMatch(object -> object.motion() != null);
        document.add(objects);
        document.commit("Open model");
        viewport.frame(model.area());
        if (objects.stream().anyMatch(SceneObject::isAnimated)) {
            if (!others && !atStart) {
                document.scene().setAnimationTime(0);
            }
            if (play) {
                document.scene().setPlaying(true);
            }
        }
        long meshes = objects.stream().filter(object -> object.content() instanceof ObjectContent.Mesh).count();
        status.show("Opened " + name + " (" + meshes + " mesh(es))");
    }
}
