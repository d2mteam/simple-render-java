package com.simplerender.importer.gltf;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.importer.gltf.SavedAnimation.Saved;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Saves mesh objects as a {@code .glb} file (binary glTF 2.0). {@link GltfModelImporter} gives them back as they
 * were, with their polygons, control points and nodes; other programs get triangles and plain materials.
 */
public final class GltfModelExporter {
    /** Files with this generator were placed in the editor, see {@link GltfModelImporter}. */
    static final String GENERATOR = "Simple Render";

    final GltfWriter file = new GltfWriter(GENERATOR);
    final GltfMaterialWriter materials = new GltfMaterialWriter(file);
    private final Map<MeshData, JsonObject> attributes = new HashMap<>();
    private final Map<MeshData, Integer> indices = new HashMap<>();

    GltfModelExporter() {
    }

    /** Writes the meshes among {@code objects}. Blocks, so the editor calls it on a background thread. */
    public static void export(List<SceneObject> objects, Path path) throws IOException {
        GltfModelExporter exporter = new GltfModelExporter();
        GltfAnimationWriter animations = new GltfAnimationWriter(exporter);
        List<Integer> animated = new ArrayList<>(); // numbers of the animation writer
        JsonArray roots = new JsonArray();
        for (SceneObject object : objects) {
            // glTF does not allow an empty mesh.
            if (object.content() instanceof ObjectContent.Mesh content && content.mesh().indexBuffer().limit() > 0) {
                if (content.motion() != null) {
                    animated.add(animations.add(object, content, true, false)[0]);
                } else {
                    roots.add(exporter.addNode(object, content, exporter.addMesh(object.name(), content)));
                }
            }
        }
        if (!animated.isEmpty()) {
            animations.finish().forEach(roots::add);
            Saved saved = new Saved(animations.placedRigs(),
                    animated.stream().map(number -> animations.part(number, true)).toList());
            JsonObject content = new JsonObject();
            content.add(SavedAnimation.KEY, new Gson().toJsonTree(saved));
            JsonObject extras = new JsonObject();
            extras.add(GltfExtras.KEY, content);
            exporter.file.root().add("extras", extras);
        }
        if (roots.isEmpty()) {
            throw new IOException("There is no mesh to save");
        }
        JsonObject scene = new JsonObject();
        scene.add("nodes", roots);
        exporter.file.add("scenes", scene);
        exporter.file.root().addProperty("scene", 0);
        exporter.file.save(path);
    }

    /** A node that shows the mesh with the number {@code mesh}, see {@link #addMesh}. Returns its number. */
    int addNode(SceneObject object, ObjectContent.Mesh content, int mesh) {
        JsonObject node = new JsonObject();
        node.addProperty("name", object.name());
        node.addProperty("mesh", mesh);
        Vector3f scale = object.transform().scale();
        boolean uneven = scale.x() != scale.y() || scale.y() != scale.z();
        if (!uneven || Arrays.equals(content.localMatrix(), Matrix4f.identity())) {
            node.add("matrix", matrix(object.modelMatrix()));
            return file.add("nodes", node);
        }
        // Stretching something that is already turned slants it, which one matrix must not do in glTF.
        node.add("matrix", matrix(content.localMatrix()));
        JsonArray children = new JsonArray();
        children.add(file.add("nodes", node));
        JsonObject parent = new JsonObject();
        parent.add("matrix", matrix(object.transform().matrix()));
        parent.add("children", children);
        return file.add("nodes", parent);
    }

    private static JsonArray matrix(float[] values) {
        JsonArray array = new JsonArray();
        for (float value : values) {
            array.add(value);
        }
        return array;
    }

    int addMesh(String name, ObjectContent.Mesh content) {
        return addMesh(name, content.mesh(), primitive(content.mesh(), content.material()));
    }

    /** The triangles of a mesh with their material, to which more may be added. */
    JsonObject primitive(MeshData data, MaterialData material) {
        JsonObject primitive = new JsonObject();
        primitive.add("attributes", attributes.computeIfAbsent(data, this::addAttributes));
        primitive.addProperty("indices", indices.computeIfAbsent(data, d -> file.addIndices(d.indices())));
        primitive.addProperty("material", materials.add(material));
        return primitive;
    }

    /** A glTF mesh of one primitive, which was made from {@code data}. */
    int addMesh(String name, MeshData data, JsonObject primitive) {
        JsonArray primitives = new JsonArray();
        primitives.add(primitive);
        JsonObject mesh = new JsonObject();
        mesh.addProperty("name", name);
        mesh.add("primitives", primitives);
        JsonObject extras = GltfExtras.ofShape(data.shape(), data.positions());
        if (extras != null) {
            mesh.add("extras", extras);
        }
        return file.add("meshes", mesh);
    }

    private JsonObject addAttributes(MeshData data) {
        JsonObject attributes = new JsonObject();
        attributes.addProperty("POSITION", file.addPositions(data.positions()));
        attributes.addProperty("NORMAL", file.addFloats(unitVectors(data.normals()), 3));
        attributes.addProperty("TANGENT", file.addFloats(tangents(data), 4));
        attributes.addProperty("TEXCOORD_0", file.addFloats(data.texCoords0(), 2));
        if (!Arrays.equals(data.texCoords0(), data.texCoords1())) {
            attributes.addProperty("TEXCOORD_1", file.addFloats(data.texCoords1(), 2));
        }
        return attributes;
    }

    private static float[] unitVectors(float[] vectors) {
        for (int i = 0; i < vectors.length; i += 3) {
            Vector3f unit = new Vector3f(vectors[i], vectors[i + 1], vectors[i + 2]).normalize();
            vectors[i] = unit.x();
            vectors[i + 1] = unit.y();
            vectors[i + 2] = unit.z();
        }
        return vectors;
    }

    /** With a fourth number that tells the side of the bitangent, see {@code GltfModelImporter.tangentFrame}. */
    private static float[] tangents(MeshData data) {
        float[] normals = data.normals();
        float[] tangents = unitVectors(data.tangents());
        float[] bitangents = data.bitangents();
        float[] result = new float[tangents.length / 3 * 4];
        for (int from = 0, to = 0; from < tangents.length; from += 3, to += 4) {
            Vector3f normal = new Vector3f(normals[from], normals[from + 1], normals[from + 2]);
            Vector3f tangent = new Vector3f(tangents[from], tangents[from + 1], tangents[from + 2]);
            Vector3f bitangent = new Vector3f(bitangents[from], bitangents[from + 1], bitangents[from + 2]);
            if (tangent.dot(tangent) == 0.0f) {
                // glTF wants unit tangents, also where the texture gives the mesh no direction
                Vector3f axis = Math.abs(normal.x()) < 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
                tangent = axis.cross(normal).normalize();
            }
            result[to] = tangent.x();
            result[to + 1] = tangent.y();
            result[to + 2] = tangent.z();
            result[to + 3] = normal.cross(tangent).dot(bitangent) < 0.0f ? -1.0f : 1.0f;
        }
        return result;
    }
}
