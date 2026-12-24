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
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Saves mesh objects as a {@code .glb} file (binary glTF 2.0), as a tree with the objects that they belong to.
 * {@link GltfModelImporter} gives them back as they were, with their polygons, control points and nodes; other
 * programs get triangles and plain materials.
 */
public final class GltfModelExporter {
    /** Files with this generator were placed in the editor, see {@link GltfModelImporter}. */
    static final String GENERATOR = "Simple Render";

    final GltfWriter file = new GltfWriter(GENERATOR);
    final GltfMaterialWriter materials = new GltfMaterialWriter(file);
    private final Map<MeshData, JsonObject> attributes = new HashMap<>();
    private final Map<MeshData, Integer> indices = new HashMap<>();
    private final Map<List<Object>, Integer> meshes = new HashMap<>(); // by mesh data and material

    GltfModelExporter() {
    }

    /**
     * Writes the meshes among {@code objects}, whether they are visible or not. Blocks, so the editor calls it on a
     * background thread.
     */
    public static void export(List<SceneObject> objects, Path path) throws IOException {
        GltfModelExporter exporter = new GltfModelExporter();
        GltfAnimationWriter animations = new GltfAnimationWriter(exporter);
        List<Integer> animated = new ArrayList<>(); // numbers of the animation writer
        for (SceneObject object : objects) {
            if (hasTriangles(object) && object.motion() != null) {
                animated.add(animations.add(object, (ObjectContent.Mesh) object.content(), true, false)[0]);
            }
        }
        if (!exporter.addScene(objects, animations)) {
            throw new IOException("There is no mesh to save");
        }
        if (!animated.isEmpty()) {
            Saved saved = new Saved(animations.placedRigs(),
                    animated.stream().map(number -> animations.part(number, true)).toList());
            JsonObject content = new JsonObject();
            content.add(SavedAnimation.KEY, new Gson().toJsonTree(saved));
            JsonObject extras = new JsonObject();
            extras.add(GltfExtras.KEY, content);
            exporter.file.root().add("extras", extras);
        }
        exporter.file.save(path);
    }

    /** glTF does not allow an empty mesh. */
    static boolean hasTriangles(SceneObject object) {
        return object.content() instanceof ObjectContent.Mesh content && content.mesh().indexBuffer().limit() > 0;
    }

    /**
     * Writes the tree of the objects as nodes, without the branches that have no mesh, and finishes the animations.
     *
     * @param animations already has the objects that move
     * @return whether there is anything to see
     */
    boolean addScene(List<SceneObject> objects, GltfAnimationWriter animations) {
        SceneTree tree = new SceneTree(objects);
        Set<Long> needed = new HashSet<>();
        for (SceneObject object : objects) {
            if (hasTriangles(object)) {
                Optional<SceneObject> holder =
                        object.motion() == null ? Optional.of(object) : tree.parent(object);
                while (holder.isPresent() && needed.add(holder.get().id())) {
                    holder = tree.parent(holder.get());
                }
            }
        }
        Map<Long, Integer> nodes = new HashMap<>(); // by object id
        GltfBones bones = new GltfBones(animations);
        tree.placed().stream().filter(object -> needed.contains(object.id()))
                .forEach(object -> nodes.put(object.id(), addNode(object, bones)));
        JsonArray roots = new JsonArray();
        BiConsumer<Long, Integer> place = (parent, node) -> {
            if (nodes.containsKey(parent)) {
                file.addChild(nodes.get(parent), node);
            } else {
                roots.add(node);
            }
        };
        objects.stream().filter(object -> needed.contains(object.id()))
                .forEach(object -> place.accept(object.parent(), nodes.get(object.id())));
        animations.finish(place);
        if (roots.isEmpty()) {
            return false;
        }
        JsonObject scene = new JsonObject();
        scene.add("nodes", roots);
        file.add("scenes", scene);
        file.root().addProperty("scene", 0);
        return true;
    }

    /** A node for the object without what belongs to it. Returns its number. */
    private int addNode(PlacedObject placed, GltfBones bones) {
        SceneObject object = placed.object();
        JsonObject node = node(object.name(), object.transform().matrix());
        int number = file.add("nodes", node);
        if (object.content() instanceof ObjectContent.Bones content) {
            GltfBones.keep(node, content.armature());
        } else if (hasTriangles(object) && placed.bones() != null) {
            bones.addBound(placed, node);
        } else if (hasTriangles(object) && object.motion() == null) {
            ObjectContent.Mesh content = (ObjectContent.Mesh) object.content();
            int mesh = addMesh(object.name(), content);
            if (isIdentity(content.localMatrix())) {
                node.addProperty("mesh", mesh);
            } else {
                file.addChild(number, addSlanted(object.name(), content.localMatrix(), mesh));
            }
        }
        return number;
    }

    /** One or two nodes that put a mesh where the local matrix of an object says. */
    private int addSlanted(String name, float[] matrix, int mesh) {
        Slant slant = Slant.of(matrix);
        JsonObject outer = node(name, slant.outer());
        GltfExtras.markSlanted(outer);
        int number = file.add("nodes", outer);
        if (isIdentity(slant.inner())) {
            outer.addProperty("mesh", mesh);
        } else {
            JsonObject inner = node(name, slant.inner());
            GltfExtras.markSlanted(inner);
            inner.addProperty("mesh", mesh);
            file.addChild(number, file.add("nodes", inner));
        }
        return number;
    }

    private static JsonObject node(String name, float[] matrix) {
        JsonObject node = new JsonObject();
        node.addProperty("name", name);
        if (!isIdentity(matrix)) {
            JsonArray numbers = new JsonArray();
            for (float number : matrix) {
                numbers.add(number);
            }
            node.add("matrix", numbers);
        }
        return node;
    }

    private static boolean isIdentity(float[] matrix) {
        return Arrays.equals(matrix, Matrix4f.identity());
    }

    /** The glTF mesh of an object that keeps still; objects with the same mesh and material share it. */
    int addMesh(String name, ObjectContent.Mesh content) {
        return meshes.computeIfAbsent(List.of(content.mesh(), content.material()),
                key -> addMesh(name, content.mesh(), primitive(content.mesh(), content.material())));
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
                tangent = normal.anyPerpendicular();
            }
            result[to] = tangent.x();
            result[to + 1] = tangent.y();
            result[to + 2] = tangent.z();
            result[to + 3] = normal.cross(tangent).dot(bitangent) < 0.0f ? -1.0f : 1.0f;
        }
        return result;
    }
}
