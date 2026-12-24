package com.simplerender.ui;

import com.simplerender.importer.gltf.GltfModelExporter;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.SaveDialog;
import com.simplerender.ui.widget.StatusBar;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** "Export model…": saves the selected objects, or without any, all that can be seen, to open them again later. */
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
        SceneTree tree = document.tree();
        List<SceneObject> selected = document.selection();
        Set<Long> chosen = selected.stream().map(SceneObject::id).collect(Collectors.toSet());
        // What belongs to a selected object comes with it. Hidden ones only if they are selected themselves.
        List<SceneObject> objects = tree.cutOut(selected).stream()
                .filter(object -> chosen.contains(object.id()) || tree.isShown(object)).toList();
        boolean all = meshes(objects) == 0;
        if (all) {
            objects = document.objects().stream().filter(tree::isShown).toList();
        }
        long meshes = meshes(objects);
        if (meshes == 0) {
            status.show("There is no mesh to export");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(all ? "Export all " + meshes + " visible mesh(es)"
                : "Export the " + meshes + " selected mesh(es)");
        chooser.setInitialFileName(selected.size() == 1 && !all
                ? selected.getFirst().name().replaceAll("[^\\p{L}\\p{N} ._-]", "_") + ".glb" : "scene.glb");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("glTF model", "*.glb"));
        List<SceneObject> exported = objects;
        SaveDialog.show(chooser, owner, ".glb").ifPresent(file -> export(exported, file));
    }

    private static long meshes(List<SceneObject> objects) {
        return objects.stream().filter(object -> object.content() instanceof ObjectContent.Mesh).count();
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
                status.show("Saved " + meshes(objects) + " mesh(es) to " + file);
            }
        }));
    }
}
