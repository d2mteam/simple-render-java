package com.simplerender.importer.obj;

import com.simplerender.asset.MaterialData;
import com.simplerender.importer.ModelImporter;
import com.simplerender.math.Matrix4f;
import com.simplerender.scene.ObjectContent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Imports Wavefront OBJ files with their MTL material libraries. Every object or group, and every
 * material within it, becomes one primitive.
 *
 * <p>{@link ObjParser} reads the file, {@link ObjMeshBuilder} makes the meshes, {@link MtlParser}
 * the materials. A missing MTL file or texture is a warning and the model still loads.
 */
public final class ObjModelImporter implements ModelImporter {
    private static final Logger logger = LoggerFactory.getLogger(ObjModelImporter.class);

    @Override
    public String[] supportedExtensions() {
        return new String[] { "obj" };
    }

    @Override
    public ImportedModel importModel(Path path) {
        ObjFile obj;
        try {
            obj = ObjParser.parse(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + path.getFileName(), e);
        }
        Map<String, MaterialData> materials = readMaterials(path, obj);
        ObjMeshBuilder meshes = new ObjMeshBuilder(obj);
        List<ObjFile.Group> groups = obj.groups();
        Map<String, Integer> nameCount = new HashMap<>();
        for (ObjFile.Group group : groups) {
            nameCount.merge(String.valueOf(group.name), 1, Integer::sum);
        }

        List<ImportedNode> nodes = new ArrayList<>();
        Set<String> unknownMaterials = new HashSet<>();
        for (ObjFile.Group group : groups) {
            MaterialData material = MaterialData.DEFAULT;
            if (group.material != null && !group.material.isEmpty()) {
                material = materials.get(group.material);
                if (material == null) {
                    if (unknownMaterials.add(group.material)) {
                        logger.warn("{}: material '{}' is not in any material library", path.getFileName(),
                                group.material);
                    }
                    material = MaterialData.DEFAULT;
                }
            }
            String name = group.name;
            if (name != null && nameCount.get(name) > 1 && group.material != null) {
                name += " [" + group.material + "]"; // one object with several materials
            }
            nodes.add(new ImportedNode(name, -1, Matrix4f.identity(),
                    new ObjectContent.Mesh(meshes.build(group), material, Matrix4f.identity())));
        }
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException(path.getFileName() + " contains no faces");
        }
        return new ImportedModel(nodes);
    }

    /** All materials of the {@code mtllib} lines, later libraries overriding earlier ones. */
    private static Map<String, MaterialData> readMaterials(Path objFile, ObjFile obj) {
        Map<String, MaterialData> materials = new HashMap<>();
        ObjTextures textures = new ObjTextures(objFile);
        for (String line : obj.materialLibraries) {
            // One line can list several files, but a single file name can also contain spaces.
            List<String> names = exists(objFile, line) ? List.of(line) : List.of(line.split("\\s+"));
            for (String name : names) {
                try {
                    materials.putAll(MtlParser.parse(resolve(objFile, name), textures));
                } catch (IOException | RuntimeException e) { // also an InvalidPathException
                    logger.warn("{}: cannot read material library '{}': {}", objFile.getFileName(), name,
                            e.toString());
                }
            }
        }
        return materials;
    }

    private static boolean exists(Path objFile, String name) {
        try {
            return Files.isRegularFile(resolve(objFile, name));
        } catch (InvalidPathException e) {
            return false;
        }
    }

    private static Path resolve(Path objFile, String name) {
        return objFile.toAbsolutePath().resolveSibling(name.replace('\\', '/'));
    }
}
