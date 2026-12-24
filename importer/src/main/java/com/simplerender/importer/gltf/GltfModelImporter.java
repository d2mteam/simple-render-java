package com.simplerender.importer.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.importer.ModelImporter;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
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
 * <p>Walks the node tree of the default scene, turns every mesh primitive into a
 * {@link MeshData} with the node's accumulated world transform, and loads its material.
 * Supports sparse accessors, normalised integer attributes and Draco-compressed meshes.
 */
public final class GltfModelImporter implements ModelImporter {
    private static final Logger logger = LoggerFactory.getLogger(GltfModelImporter.class);
    private static final String DRACO = "KHR_draco_mesh_compression";

    /** A primitive found while walking the nodes, before its material is loaded. */
    private record FoundPrimitive(String name, GltfAnimationReader.Result shape, int materialIndex) {
    }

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

        List<FoundPrimitive> found = new ArrayList<>();
        GltfAnimationReader animations = new GltfAnimationReader(document);
        for (int node : rootNodes(document)) {
            visitNode(document, animations, node, Matrix4f.identity(), found);
        }

        GltfMaterialLoader materials = new GltfMaterialLoader(document);
        List<ImportedPrimitive> primitives = new ArrayList<>();
        for (FoundPrimitive primitive : found) {
            float scale = Matrix4f.averageScale(primitive.shape().transform());
            primitives.add(new ImportedPrimitive(
                    primitive.name(), primitive.shape().mesh(), materials.load(primitive.materialIndex(), scale),
                    primitive.shape().transform(), primitive.shape().motion()));
        }
        logger.info("Imported {} primitive(s) from {}", primitives.size(), path.getFileName());
        JsonObject asset = document.root().getAsJsonObject("asset");
        boolean placed = asset != null && asset.has("generator")
                && asset.get("generator").getAsString().equals(GltfModelExporter.GENERATOR);
        return new ImportedModel(primitives, placed);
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

    private void visitNode(GltfDocument document, GltfAnimationReader animations, int nodeIndex,
            float[] parentTransform, List<FoundPrimitive> out) {
        JsonObject node = document.object("nodes", nodeIndex);
        if (node == null) {
            return;
        }
        float[] transform = Matrix4f.multiply(parentTransform, localTransform(node));
        if (node.has("mesh")) {
            JsonObject mesh = document.object("meshes", node.get("mesh").getAsInt());
            JsonArray primitives = mesh == null ? new JsonArray() : GltfDocument.array(mesh, "primitives");
            String name = name(node, mesh);
            for (int i = 0; i < primitives.size(); i++) {
                JsonObject primitive = primitives.get(i).getAsJsonObject();
                ReadPrimitive read = readPrimitive(document, primitive, mesh);
                if (read != null) {
                    String primitiveName = name != null && primitives.size() > 1 ? name + " " + (i + 1) : name;
                    out.add(new FoundPrimitive(primitiveName,
                            animations.apply(nodeIndex, primitive, read.mesh(), read.decoded(), transform),
                            GltfDocument.intOr(primitive, "material", -1)));
                }
            }
        }
        for (JsonElement child : GltfDocument.array(node, "children")) {
            visitNode(document, animations, child.getAsInt(), transform, out);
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
