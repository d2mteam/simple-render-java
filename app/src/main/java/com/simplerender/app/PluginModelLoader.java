package com.simplerender.app;

import com.simplerender.plugin.api.ModelImporter.ImportedPrimitive;
import com.simplerender.plugin.host.ModelImportService;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.ModelLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Lets the editor open every file type that an importer plugin supports. */
final class PluginModelLoader implements ModelLoader {
    private final ModelImportService importers;

    PluginModelLoader(ModelImportService importers) {
        this.importers = importers;
    }

    @Override
    public List<String> supportedExtensions() {
        return importers.supportedExtensions();
    }

    @Override
    public List<SceneObject> load(Path file) {
        List<ImportedPrimitive> primitives = importers.importModel(file).primitives();
        String fileName = file.getFileName().toString();
        List<SceneObject> objects = new ArrayList<>();
        for (ImportedPrimitive primitive : primitives) {
            String name = primitive.name() != null ? primitive.name()
                    : primitives.size() == 1 ? fileName : fileName + " #" + objects.size();
            objects.add(SceneObject.mesh(name, primitive.meshData(), primitive.materialData(), primitive.transform()));
        }
        return objects;
    }
}
