package com.simplerender.importer;

import com.simplerender.importer.ModelImporter.ImportedModel;
import com.simplerender.importer.ModelImporter.ImportedPrimitive;
import com.simplerender.importer.gltf.GltfModelImporter;
import com.simplerender.importer.obj.ObjModelImporter;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The model formats the editor can open (OBJ + MTL, glTF / GLB), and the one place that picks the importer for a
 * file. Whatever goes wrong in an importer, even a missing library, comes out as a {@link ModelImportException}
 * whose message names the file and the reason.
 */
public final class ModelImporters {
    private static final Logger logger = LoggerFactory.getLogger(ModelImporters.class);

    private final List<ModelImporter> importers = List.of(new ObjModelImporter(), new GltfModelImporter());

    /** File extensions (without the dot) that some importer can read, e.g. {@code obj}. */
    public List<String> supportedExtensions() {
        List<String> extensions = new ArrayList<>();
        for (ModelImporter importer : importers) {
            for (String extension : importer.supportedExtensions()) {
                extensions.add(extension.toLowerCase(Locale.ROOT));
            }
        }
        return extensions;
    }

    /**
     * Reads a model file into scene objects, named as in the file or after the file. A model stands on the floor,
     * unless it was saved in this editor: then it is where it was. Blocks, so the editor calls it on a background
     * thread.
     *
     * @throws ModelImportException if no importer reads the file type, or the importer fails
     */
    public List<SceneObject> load(Path file) {
        String fileName = String.valueOf(file.getFileName());
        ModelImporter importer = importerFor(file, fileName);
        logger.info("Importing {} with {}", file, importer.getClass().getSimpleName());
        ImportedModel model = importWith(importer, file, fileName);
        List<ImportedPrimitive> primitives = model.primitives();
        List<SceneObject> objects = new ArrayList<>();
        for (ImportedPrimitive primitive : primitives) {
            String name = primitive.name() != null ? primitive.name()
                    : primitives.size() == 1 ? fileName : fileName + " #" + objects.size();
            objects.add(SceneObject.mesh(name, primitive.meshData(), primitive.materialData(), primitive.transform()));
        }
        return model.placed() ? objects : standOnFloor(objects);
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

    private ModelImporter importerFor(Path file, String fileName) {
        String extension = extensionOf(file);
        for (ModelImporter importer : importers) {
            for (String supported : importer.supportedExtensions()) {
                if (supported.equalsIgnoreCase(extension)) {
                    return importer;
                }
            }
        }
        throw new ModelImportException("Cannot import " + fileName + ": no importer for '." + extension
                + "' files (supported: " + supportedExtensions() + ")");
    }

    /** Runs an importer so that nothing it throws, not even a missing library, reaches the caller unexplained. */
    private static ImportedModel importWith(ModelImporter importer, Path path, String fileName) {
        try {
            ImportedModel model = importer.importModel(path);
            if (model == null || model.primitives().isEmpty()) {
                throw new ModelImportException("Cannot import " + fileName + ": the file contains no meshes");
            }
            return model;
        } catch (ModelImportException e) {
            throw e;
        } catch (OutOfMemoryError e) {
            throw new ModelImportException("Cannot import " + fileName + ": the file is too large for the memory", e);
        } catch (RuntimeException | LinkageError e) {
            logger.warn("Importing {} failed", path, e);
            throw new ModelImportException("Cannot import " + fileName + ": " + reasonOf(e), e);
        }
    }

    /** The message of the exception, with the one of its cause if that adds something. */
    private static String reasonOf(Throwable error) {
        String reason = error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
        Throwable cause = error.getCause();
        if (cause != null && cause.getMessage() != null && !reason.contains(cause.getMessage())) {
            reason += ": " + cause.getMessage();
        }
        return reason;
    }

    private static String extensionOf(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
