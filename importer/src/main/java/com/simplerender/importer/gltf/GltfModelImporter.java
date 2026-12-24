package com.simplerender.importer.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.importer.ModelImporter;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import java.io.IOException;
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
 * Imports glTF 2.0 files ({@code .gltf} and {@code .glb}).
 *
 * <p>Keeps the node tree of the default scene, as far as there are meshes in it. A mesh with several primitives
 * becomes several objects in one. What clips or joints move is not at its place in the tree, but in the node that
 * holds all of its bones.
 *
 * <p>Supports sparse accessors, normalised integer attributes and Draco-compressed meshes.
 */
public final class GltfModelImporter implements ModelImporter {
    private static final Logger logger = LoggerFactory.getLogger(GltfModelImporter.class);
    private static final String DRACO = "KHR_draco_mesh_compression";

    /** The vertices of a primitive, and the attributes that came out of the Draco decoder, or {@code null}. */
    record ReadPrimitive(MeshData mesh, Map<String, float[]> decoded) {
    }

    @Override
    public String[] supportedExtensions() {
        return new String[] { "gltf", "glb" };
    }

    @Override
    public ImportedModel importModel(Path path) {
        GltfDocument document;
        try {
            document = GltfDocument.load(path);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Failed to read glTF file: " + path, e);
        }

        JsonObject asset = document.root().getAsJsonObject("asset");
        boolean fromHere = asset != null && asset.has("generator")
                && asset.get("generator").getAsString().equals(GltfModelExporter.GENERATOR);
        Walk walk = new Walk(document, fromHere);
        for (int node : rootNodes(document)) {
            walk.visit(node, -1, Matrix4f.identity());
        }
        List<ImportedNode> nodes = walk.finish();
        logger.info("Imported {} object(s) from {}", nodes.size(), path.getFileName());
        return new ImportedModel(nodes, fromHere);
    }

    // ---- Scene graph ------------------------------------------------------------------------

    /** The nodes of the default scene, or every node that is nobody's child if there is no scene. */
    private static List<Integer> rootNodes(GltfDocument document) {
        JsonObject root = document.root();
        JsonObject scene = document.object("scenes", GltfDocument.intOr(root, "scene", 0));
        List<Integer> roots = new ArrayList<>();
        if (scene != null) {
            for (JsonElement node : GltfDocument.array(scene, "nodes")) {
                roots.add(node.getAsInt());
            }
            return roots;
        }
        JsonArray nodes = GltfDocument.array(root, "nodes");
        Set<Integer> children = new HashSet<>();
        for (JsonElement node : nodes) {
            for (JsonElement child : GltfDocument.array(node.getAsJsonObject(), "children")) {
                children.add(child.getAsInt());
            }
        }
        for (int i = 0; i < nodes.size(); i++) {
            if (!children.contains(i)) {
                roots.add(i);
            }
        }
        return roots;
    }

    /** Goes through the nodes from the top down, and collects what becomes of them. */
    private final class Walk {
        private final GltfDocument document;
        private final boolean fromHere;
        private final GltfAnimationReader animations;
        private final GltfMaterialLoader materials;
        private final List<ImportedNode> nodes = new ArrayList<>();
        private final List<ImportedNode> moving = new ArrayList<>(); // their parents are still nodes of the file
        private final Map<Integer, Integer> numbers = new HashMap<>(); // from a node of the file to one of ours

        /** @param fromHere whether this editor has written the file, so that nothing else has changed it */
        Walk(GltfDocument document, boolean fromHere) {
            this.document = document;
            this.fromHere = fromHere;
            animations = new GltfAnimationReader(document);
            materials = new GltfMaterialLoader(document);
        }

        /**
         * Adds a node with all that is below it, unless there is nothing to see.
         *
         * @param parentWorld the matrix from the parent to the world
         * @return whether something was added
         */
        boolean visit(int nodeIndex, int parent, float[] parentWorld) {
            JsonObject node = document.object("nodes", nodeIndex);
            if (node == null) {
                return false;
            }
            float[] matrix = localTransform(node);
            float[] world = Matrix4f.multiply(parentWorld, matrix);
            int index = nodes.size();
            numbers.put(nodeIndex, index);
            JsonObject mesh = node.has("mesh") ? document.object("meshes", node.get("mesh").getAsInt()) : null;
            String name = name(node, mesh);
            List<ImportedNode> parts = parts(nodeIndex, index, mesh, name, world);
            ObjectContent own = parts.size() == 1 ? parts.getFirst().content()
                    : fromHere ? GltfBones.bones(node) : null;
            boolean seen = own != null || !parts.isEmpty() || animations.isHolder(nodeIndex);
            nodes.add(null); // its place, before its children
            if (parts.size() > 1) {
                nodes.addAll(parts);
            }
            for (JsonElement child : GltfDocument.array(node, "children")) {
                int childIndex = child.getAsInt();
                ObjectContent slanted = own == null ? slantedMesh(childIndex, world) : null;
                own = slanted != null ? slanted : own;
                seen |= slanted != null || visit(childIndex, index, world);
            }
            if (seen) {
                nodes.set(index, new ImportedNode(name, parent, matrix, own != null ? own : new ObjectContent.Empty()));
            } else {
                nodes.subList(index, nodes.size()).clear();
            }
            return seen;
        }

        /** The mesh of nodes that only exist because their parent could not hold it (see {@link Slant}), or null. */
        private ObjectContent.Mesh slantedMesh(int nodeIndex, float[] parentWorld) {
            JsonObject node = document.object("nodes", nodeIndex);
            if (node == null || !GltfExtras.isSlanted(node)) {
                return null;
            }
            float[] matrix = localTransform(node);
            float[] world = Matrix4f.multiply(parentWorld, matrix);
            if (!node.has("mesh")) {
                JsonArray children = GltfDocument.array(node, "children");
                ObjectContent.Mesh inner = children.size() == 1
                        ? slantedMesh(children.get(0).getAsInt(), world) : null;
                return inner == null ? null
                        : inner.withLocalMatrix(Matrix4f.multiply(matrix, inner.localMatrix()));
            }
            List<ImportedNode> parts = parts(nodeIndex, -1, document.object("meshes", node.get("mesh").getAsInt()),
                    null, world);
            return parts.size() == 1
                    ? ((ObjectContent.Mesh) parts.getFirst().content()).withLocalMatrix(matrix) : null;
        }

        /** The primitives of a mesh that are where its node is. The others go to {@link #moving}. */
        private List<ImportedNode> parts(int nodeIndex, int parent, JsonObject mesh, String name, float[] world) {
            List<ImportedNode> parts = new ArrayList<>();
            JsonArray primitives = mesh == null ? new JsonArray() : GltfDocument.array(mesh, "primitives");
            for (int i = 0; i < primitives.size(); i++) {
                JsonObject primitive = primitives.get(i).getAsJsonObject();
                ReadPrimitive read = readPrimitive(document, primitive, mesh);
                if (read == null) {
                    continue;
                }
                if (fromHere && GltfBones.isBound(document.object("nodes", nodeIndex))) {
                    MaterialData material = materials.load(GltfDocument.intOr(primitive, "material", -1), 1);
                    parts.add(new ImportedNode(name, parent, Matrix4f.identity(), GltfBones.bound(
                            document.object("nodes", nodeIndex), read.mesh(), material)));
                    continue;
                }
                GltfAnimationReader.Result shape =
                        animations.apply(nodeIndex, primitive, read.mesh(), read.decoded());
                boolean moves = shape.matrix() != null;
                float scale = Matrix4f.averageScale(moves ? shape.matrix() : world);
                (moves ? moving : parts).add(new ImportedNode(
                        name != null && primitives.size() > 1 ? name + " " + (i + 1) : name,
                        moves ? animations.holder(nodeIndex) : parent,
                        moves ? shape.matrix() : Matrix4f.identity(),
                        new ObjectContent.Mesh(shape.mesh(),
                                materials.load(GltfDocument.intOr(primitive, "material", -1), scale),
                                Matrix4f.identity()).withMotion(shape.motion())));
            }
            return parts;
        }

        /** All that was found. */
        List<ImportedNode> finish() {
            for (ImportedNode node : moving) {
                nodes.add(new ImportedNode(node.name(), numbers.getOrDefault(node.parent(), -1), node.matrix(),
                        node.content()));
            }
            return nodes;
        }
    }

    /** The node's name, else the mesh's name, else {@code null}. */
    private static String name(JsonObject node, JsonObject mesh) {
        for (JsonObject named : new JsonObject[] { node, mesh }) {
            if (named != null && named.has("name") && !named.get("name").getAsString().isBlank()) {
                return named.get("name").getAsString();
            }
        }
        return null;
    }

    /** A node's transform: either a {@code matrix} or translation * rotation * scale. */
    private static float[] localTransform(JsonObject node) {
        if (node.has("matrix")) {
            return floats(node.getAsJsonArray("matrix"));
        }
        float[] t = node.has("translation") ? floats(node.getAsJsonArray("translation")) : new float[] { 0, 0, 0 };
        float[] r = node.has("rotation") ? floats(node.getAsJsonArray("rotation")) : new float[] { 0, 0, 0, 1 };
        float[] s = node.has("scale") ? floats(node.getAsJsonArray("scale")) : new float[] { 1, 1, 1 };

        return Matrix4f.fromQuaternion(t, r, s);
    }

    // ---- Mesh primitives --------------------------------------------------------------------

    /** Reads one primitive's vertex data, or returns {@code null} if it cannot be used. */
    ReadPrimitive readPrimitive(GltfDocument document, JsonObject primitive, JsonObject mesh) {
        JsonObject attributes = primitive.getAsJsonObject("attributes");
        boolean draco = primitive.has("extensions") && primitive.getAsJsonObject("extensions").has(DRACO);

        float[] positions;
        float[] normals;
        float[] texCoords0;
        float[] texCoords1;
        int[] indices;
        Map<String, float[]> attributesDecoded = null;
        if (draco) {
            DracoDecoder.DecodedDracoMesh decoded;
            try {
                decoded = decodeDraco(document, primitive);
            } catch (RuntimeException | LinkageError e) {
                logger.error("Skipping a Draco-compressed primitive that could not be decoded", e);
                return null;
            }
            if (decoded == null || decoded.attributes().get("POSITION") == null) {
                logger.warn("Skipping a Draco primitive without positions");
                return null;
            }
            attributesDecoded = decoded.attributes();
            positions = decoded.attributes().get("POSITION");
            normals = decoded.attributes().get("NORMAL");
            texCoords0 = decoded.attributes().get("TEXCOORD_0");
            texCoords1 = decoded.attributes().get("TEXCOORD_1");
            indices = decoded.indices();
        } else {
            if (!attributes.has("POSITION")) {
                return null;
            }
            positions = document.readFloats(attributes.get("POSITION").getAsInt(), 3);
            normals = optionalFloats(document, attributes, "NORMAL", 3);
            texCoords0 = optionalFloats(document, attributes, "TEXCOORD_0", 2);
            texCoords1 = optionalFloats(document, attributes, "TEXCOORD_1", 2);
            indices = primitive.has("indices") ? document.readIndices(primitive.get("indices").getAsInt()) : null;
        }
        if (positions.length == 0) {
            return null;
        }

        int vertexCount = positions.length / 3;
        if (indices == null || indices.length == 0) {
            indices = sequentialIndices(vertexCount); // non-indexed: vertices are already in triangle order
        }
        if (!hasUsableNormals(normals, positions.length)) {
            normals = computeNormals(positions, indices);
        }

        float[] tangents = draco ? null : optionalFloats(document, attributes, "TANGENT", 4);
        if (tangents != null && tangents.length == vertexCount * 4) {
            float[][] frame = tangentFrame(tangents, normals);
            return new ReadPrimitive(new MeshData(positions, normals, frame[0], frame[1], texCoords0, texCoords1,
                    indices, shape(mesh, positions)), attributesDecoded);
        }
        MeshData data = new MeshData(positions, normals, texCoords0, texCoords1, indices); // tangents are generated
        return new ReadPrimitive(data, attributesDecoded);
    }

    /** What the mesh was made from, if this editor has saved it. */
    private static Shape shape(JsonObject mesh, float[] positions) {
        try {
            return GltfExtras.shape(mesh, positions);
        } catch (RuntimeException e) {
            logger.warn("Could not read what a mesh was made from; it opens as triangles", e);
            return null;
        }
    }

    private static float[] optionalFloats(GltfDocument document, JsonObject attributes, String name, int size) {
        return attributes.has(name) ? document.readFloats(attributes.get(name).getAsInt(), size) : null;
    }

    private DracoDecoder.DecodedDracoMesh decodeDraco(GltfDocument document, JsonObject primitive) {
        JsonObject draco = primitive.getAsJsonObject("extensions").getAsJsonObject(DRACO);
        JsonObject attributes = primitive.getAsJsonObject("attributes");
        Map<String, DracoDecoder.AttributeSpec> specs = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : draco.getAsJsonObject("attributes").entrySet()) {
            if (!attributes.has(entry.getKey())) {
                continue;
            }
            JsonObject accessor = document.object("accessors", attributes.get(entry.getKey()).getAsInt());
            specs.put(entry.getKey(), new DracoDecoder.AttributeSpec(
                    entry.getValue().getAsInt(),
                    GltfDocument.componentCount(accessor),
                    accessor.get("count").getAsInt()));
        }
        byte[] compressed = document.bufferViewBytes(draco.get("bufferView").getAsInt());
        return DracoDecoder.getInstance().decode(compressed, specs);
    }

    /**
     * glTF tangents are vec4: xyz plus w = +-1, the side the bitangent points to (bitangent = (N x T) * w).
     * w = -1 is common on mirrored UVs. The tangent is made perpendicular to the normal first.
     */
    private static float[][] tangentFrame(float[] tangents4, float[] normals) {
        int vertexCount = tangents4.length / 4;
        float[] tangents = new float[vertexCount * 3];
        float[] bitangents = new float[vertexCount * 3];
        for (int v = 0; v < vertexCount; v++) {
            Vector3f normal = new Vector3f(normals[v * 3], normals[v * 3 + 1], normals[v * 3 + 2]).normalize();
            Vector3f tangent = new Vector3f(tangents4[v * 4], tangents4[v * 4 + 1], tangents4[v * 4 + 2]);
            tangent = tangent.subtract(normal.scale(normal.dot(tangent))).normalize();
            Vector3f bitangent = normal.cross(tangent).scale(tangents4[v * 4 + 3] < 0 ? -1.0f : 1.0f);
            tangents[v * 3] = tangent.x();
            tangents[v * 3 + 1] = tangent.y();
            tangents[v * 3 + 2] = tangent.z();
            bitangents[v * 3] = bitangent.x();
            bitangents[v * 3 + 1] = bitangent.y();
            bitangents[v * 3 + 2] = bitangent.z();
        }
        return new float[][] { tangents, bitangents };
    }

    /** True if there is one normal per vertex and at least one of them is non-zero. */
    private static boolean hasUsableNormals(float[] normals, int expectedLength) {
        if (normals == null || normals.length != expectedLength) {
            return false;
        }
        for (int i = 0; i < normals.length; i += 3) {
            if (normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2] > 1e-8f) {
                return true;
            }
        }
        return false;
    }

    /** Smooth normals: each vertex gets the normalised sum of its triangles' face normals. */
    private static float[] computeNormals(float[] positions, int[] indices) {
        float[] normals = new float[positions.length];
        for (int i = 0; i + 2 < indices.length; i += 3) {
            int p0 = indices[i] * 3;
            int p1 = indices[i + 1] * 3;
            int p2 = indices[i + 2] * 3;
            if (Math.max(p0, Math.max(p1, p2)) + 2 >= positions.length) {
                continue;
            }
            float x1 = positions[p1] - positions[p0];
            float y1 = positions[p1 + 1] - positions[p0 + 1];
            float z1 = positions[p1 + 2] - positions[p0 + 2];
            float x2 = positions[p2] - positions[p0];
            float y2 = positions[p2 + 1] - positions[p0 + 1];
            float z2 = positions[p2 + 2] - positions[p0 + 2];
            float nx = y1 * z2 - z1 * y2;
            float ny = z1 * x2 - x1 * z2;
            float nz = x1 * y2 - y1 * x2;
            for (int p : new int[] { p0, p1, p2 }) {
                normals[p] += nx;
                normals[p + 1] += ny;
                normals[p + 2] += nz;
            }
        }
        for (int i = 0; i < normals.length; i += 3) {
            float length = (float) Math.sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1]
                    + normals[i + 2] * normals[i + 2]);
            if (length < 1e-6f) {
                normals[i] = 0.0f;
                normals[i + 1] = 1.0f;
                normals[i + 2] = 0.0f;
            } else {
                normals[i] /= length;
                normals[i + 1] /= length;
                normals[i + 2] /= length;
            }
        }
        return normals;
    }

    private static int[] sequentialIndices(int vertexCount) {
        int[] indices = new int[vertexCount];
        for (int i = 0; i < vertexCount; i++) {
            indices[i] = i;
        }
        return indices;
    }

    private static float[] floats(JsonArray array) {
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }
}
