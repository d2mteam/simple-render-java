package com.simplerender.importer;

import com.simplerender.scene.ObjectContent;
import java.nio.file.Path;
import java.util.List;

/**
 * Reads one model file format into meshes, materials and the transforms that place them.
 * {@link ModelImporters} picks the importer by the file's extension.
 */
public interface ModelImporter {
    String[] supportedExtensions();

    ImportedModel importModel(Path path);

    /**
     * What a model file holds.
     *
     * @param nodes  each comes after the one it belongs to
     * @param placed whether they were put in their places in this editor, and must not be moved
     */
    record ImportedModel(List<ImportedNode> nodes, boolean placed) {
        public ImportedModel(List<ImportedNode> nodes) {
            this(nodes, false);
        }
    }

    /**
     * One object of a model file.
     *
     * @param name    the name in the file, or {@code null} if it has none
     * @param parent  index of the node that this one belongs to, or -1
     * @param matrix  column-major matrix that places it there; a mesh that moves, in its rest pose
     * @param content a mesh, or {@link ObjectContent.Empty} if it only holds others together
     */
    record ImportedNode(String name, int parent, float[] matrix, ObjectContent content) {
    }
}
