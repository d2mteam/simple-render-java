package com.simplerender.ui;

import com.simplerender.importer.gltf.GltfModelExporter;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** "Export model…": saves the selected meshes, or without any, all that can be seen, to open them again later. */
final class ExportModel {
    private final Document document;
    private final StatusBar status;
    private final Executor executor;

    ExportModel(Document document, StatusBar status, Executor executor) {
        this.document = document;
        this.status = status;
        this.executor = executor;
    }

    void run(Window owner) {
        List<SceneObject> selected = meshes(document.selection());
        List<SceneObject> objects = !selected.isEmpty() ? selected
                : meshes(document.objects().stream().filter(SceneObject::visible).toList());
        if (objects.isEmpty()) {
            status.show("There is no mesh to export");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(selected.isEmpty() ? "Export all " + objects.size() + " visible mesh(es)"
                : "Export the " + objects.size() + " selected mesh(es)");
        chooser.setInitialFileName(objects.size() == 1
                ? objects.getFirst().name().replaceAll("[^\\p{L}\\p{N} ._-]", "_") + ".glb" : "scene.glb");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("glTF model", "*.glb"));
        File file = chooser.showSaveDialog(owner);
        if (file != null) {
            export(objects, file.getName().toLowerCase().endsWith(".glb") ? file.toPath()
                    : file.toPath().resolveSibling(file.getName() + ".glb"));
        }
    }

    private static List<SceneObject> meshes(List<SceneObject> objects) {
        return objects.stream().filter(object -> object.content() instanceof ObjectContent.Mesh).toList();
    }

    /** The objects are immutable, so work can go on in the editor in the meantime. */
    private void export(List<SceneObject> objects, Path file) {
        status.show("Saving " + file.getFileName() + "…");
        CompletableFuture.runAsync(() -> {
            try {
                GltfModelExporter.export(objects, file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, executor).whenComplete((nothing, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.showError("Could not save " + file.getFileName(),
                        error.getCause() != null ? error.getCause() : error);
            } else {
                status.show("Saved " + objects.size() + " mesh(es) to " + file);
            }
        }));
    }
}
