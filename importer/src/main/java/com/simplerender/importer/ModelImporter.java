package com.simplerender.importer;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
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
     * Bundle of imported primitives that make up a model file.
     */
    record ImportedModel(List<ImportedPrimitive> primitives) {
    }

    /**
     * Single renderable primitive with mesh, material, and local transform.
     *
     * @param name      the name in the file, or {@code null} if it has none
     * @param transform column-major matrix that places the mesh in the scene
     */
    record ImportedPrimitive(String name, MeshData meshData, MaterialData materialData, float[] transform) {
    }
}
