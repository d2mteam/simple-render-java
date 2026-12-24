package com.simplerender.importer;

import com.simplerender.animation.MeshMotion;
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
     *
     * @param placed whether they were put in their places in this editor, and must not be moved
     */
    record ImportedModel(List<ImportedPrimitive> primitives, boolean placed) {
        public ImportedModel(List<ImportedPrimitive> primitives) {
            this(primitives, false);
        }
    }

    /**
     * Single renderable primitive with mesh, material, and local transform.
     *
     * @param name      the name in the file, or {@code null} if it has none
     * @param transform column-major matrix that places the mesh in the scene
     * @param motion    how the mesh moves, or {@code null} if it does not
     */
    record ImportedPrimitive(String name, MeshData meshData, MaterialData materialData, float[] transform,
            MeshMotion motion) {
        public ImportedPrimitive(String name, MeshData meshData, MaterialData materialData, float[] transform) {
            this(name, meshData, materialData, transform, null);
        }
    }
}
