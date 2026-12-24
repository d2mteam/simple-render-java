package com.simplerender.importer.gltf;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.Shape;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.ModifiedMesh;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.spline.Spline;
import com.simplerender.math.Vector3f;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * What glTF has no place for, kept in the {@code extras} that every glTF object may have: the {@link Shape} of a
 * mesh, and all values and nodes of a material. Other programs ignore it.
 *
 * <p>Each of these has a checksum of the standard data it belongs to. If another program has changed that data but
 * kept the extras, they no longer fit, and are left out.
 */
final class GltfExtras {
    static final String KEY = "simpleRender";
    private static final String CHECKSUM = "checksum";

    /** Finds a picture of the file. */
    interface Images {
        TextureData find(String name, TextureColorSpace colorSpace);
    }

    /** Gives a picture a place in the file, and returns its name. */
    interface ImageStore {
        String add(TextureData image);
    }

    private record ImageName(String image, TextureColorSpace colorSpace) {
    }

    /**
     * A {@link PolygonMesh} as a few long arrays.
     *
     * @param sizes   how many corners each face has; the other arrays have the corners of all faces in a row
     * @param uvs     {@link Face#UV_SIZE} for each corner; not a number for a face without any
     * @param sharp   1 if the edge after the corner is sharp, else 0
     */
    private record Polygons(float[] vertices, int[] sizes, int[] corners, float[] uvs, int[] sharp) {
    }

    /** The modifiers of a {@link ModifiedMesh}; its base is kept as polygons. */
    private record Modifiers(boolean mirrorX, boolean mirrorY, boolean mirrorZ, int subdivision) {
    }

    private GltfExtras() {
    }

    // ---- Nodes ------------------------------------------------------------------------------

    /** Keeps something with a node that is being written. */
    static void keep(JsonObject node, String name, JsonElement value) {
        JsonObject content = kept(node);
        content.add(name, value);
        JsonObject extras = new JsonObject();
        extras.add(KEY, content);
        node.add("extras", extras);
    }

    /** All that was kept with a node, which may be nothing. */
    static JsonObject kept(JsonObject node) {
        return node.get("extras") instanceof JsonObject extras && extras.get(KEY) instanceof JsonObject content
                ? content : new JsonObject();
    }

    /** Marks a node that only exists to slant the mesh of its parent, see {@link Slant}. */
    static void markSlanted(JsonObject node) {
        keep(node, "slanted", new JsonPrimitive(true));
    }

    static boolean isSlanted(JsonObject node) {
        return kept(node).has("slanted");
    }

    // ---- Meshes -----------------------------------------------------------------------------

    /** The extras of a mesh, or {@code null} if it is not known what its triangles were made from. */
    static JsonObject ofShape(Shape shape, float[] positions) {
        Gson gson = arrays().create();
        JsonObject content = new JsonObject();
        if (shape instanceof Spline spline) {
            content.add("spline", gson.toJsonTree(spline));
        } else if (shape instanceof PolygonMesh mesh) {
            content.add("polygons", gson.toJsonTree(flatten(mesh)));
        } else if (shape instanceof ModifiedMesh modified) {
            content.add("polygons", gson.toJsonTree(flatten(modified.base())));
            content.add("modifiers", gson.toJsonTree(new Modifiers(modified.mirrorX(), modified.mirrorY(),
                    modified.mirrorZ(), modified.subdivision())));
        } else {
            return null;
        }
        return wrap(content, checksum(positions));
    }

    /** The shape kept with a mesh, or {@code null} if there is none that fits. */
    static Shape shape(JsonObject mesh, float[] positions) {
        JsonObject content = unwrap(mesh, () -> checksum(positions));
        if (content == null) {
            return null;
        }
        Gson gson = arrays().create();
        if (content.has("spline")) {
            Spline spline = gson.fromJson(content.get("spline"), Spline.class);
            boolean isGrid = spline.columns() >= 2 && !spline.points().isEmpty()
                    && spline.points().size() % spline.columns() == 0;
            require(isGrid && spline.interpolation() != null && spline.resolution() >= 1);
            return spline;
        }
        if (!content.has("polygons")) {
            return null;
        }
        PolygonMesh polygons = unflatten(gson.fromJson(content.get("polygons"), Polygons.class));
        if (!content.has("modifiers")) {
            return polygons;
        }
        Modifiers modifiers = gson.fromJson(content.get("modifiers"), Modifiers.class);
        return new ModifiedMesh(polygons, modifiers.mirrorX(), modifiers.mirrorY(), modifiers.mirrorZ(),
                modifiers.subdivision()).simplified();
    }

    private static Polygons flatten(PolygonMesh mesh) {
        float[] vertices = new float[mesh.vertices().size() * 3];
        for (int i = 0; i < mesh.vertices().size(); i++) {
            Vector3f vertex = mesh.vertices().get(i);
            vertices[i * 3] = vertex.x();
            vertices[i * 3 + 1] = vertex.y();
            vertices[i * 3 + 2] = vertex.z();
        }
        int[] sizes = mesh.faces().stream().mapToInt(Face::size).toArray();
        int count = Arrays.stream(sizes).sum();
        int[] corners = new int[count];
        float[] uvs = new float[count * Face.UV_SIZE];
        Arrays.fill(uvs, Float.NaN);
        int[] sharp = new int[count];
        int at = 0;
        for (Face face : mesh.faces()) {
            System.arraycopy(face.vertices(), 0, corners, at, face.size());
            if (face.uvs() != null) {
                System.arraycopy(face.uvs(), 0, uvs, at * Face.UV_SIZE, face.uvs().length);
            }
            for (int i = 0; i < face.size(); i++) {
                sharp[at + i] = face.sharp()[i] ? 1 : 0;
            }
            at += face.size();
        }
        return new Polygons(vertices, sizes, corners, uvs, sharp);
    }

    private static PolygonMesh unflatten(Polygons polygons) {
        List<Vector3f> vertices = new ArrayList<>();
        for (int i = 0; i + 2 < polygons.vertices.length; i += 3) {
            vertices.add(new Vector3f(polygons.vertices[i], polygons.vertices[i + 1], polygons.vertices[i + 2]));
        }
        require(Arrays.stream(polygons.corners).allMatch(corner -> corner >= 0 && corner < vertices.size()));
        List<Face> faces = new ArrayList<>();
        int at = 0;
        for (int size : polygons.sizes) {
            require(size >= 3);
            float[] uvs = Arrays.copyOfRange(polygons.uvs, at * Face.UV_SIZE, (at + size) * Face.UV_SIZE);
            boolean[] sharp = new boolean[size];
            for (int i = 0; i < size; i++) {
                sharp[i] = polygons.sharp[at + i] != 0;
            }
            faces.add(new Face(Arrays.copyOfRange(polygons.corners, at, at + size),
                    Float.isNaN(uvs[0]) ? null : uvs, sharp));
            at += size;
        }
        require(at == polygons.corners.length);
        return new PolygonMesh(vertices, faces);
    }

    // ---- Materials --------------------------------------------------------------------------

    /** @param standard the material as glTF has it, without extras */
    static JsonObject ofMaterial(MaterialData material, JsonObject standard, ImageStore images) {
        return wrap(materials(images, null).toJsonTree(material).getAsJsonObject(), checksum(standard));
    }

    /** The material kept with a glTF material, or {@code null} if there is none that fits. */
    static MaterialData material(JsonObject gltfMaterial, Images images) {
        JsonObject content = unwrap(gltfMaterial, () -> {
            JsonObject standard = gltfMaterial.deepCopy();
            standard.remove("extras");
            return checksum(standard);
        });
        if (content == null) {
            return null;
        }
        // Values that did not exist yet when the file was written get their default.
        Gson gson = materials(null, images);
        JsonObject values = gson.toJsonTree(MaterialData.DEFAULT).getAsJsonObject();
        content.asMap().forEach(values::add);
        return gson.fromJson(values, MaterialData.class);
    }

    /** Pictures are written as their name, and a node's value with the name of its record. */
    private static Gson materials(ImageStore store, Images images) {
        JsonSerializer<TextureData> writeImage = (image, type, context) ->
                context.serialize(new ImageName(store.add(image), image.colorSpace()));
        JsonDeserializer<TextureData> readImage = (json, type, context) -> {
            ImageName name = context.deserialize(json, ImageName.class);
            TextureData image = images.find(name.image(), name.colorSpace());
            if (image == null) {
                throw new JsonParseException("The image " + name.image() + " is missing");
            }
            return image;
        };
        JsonSerializer<NodeValue> writeValue = (value, type, context) -> {
            JsonObject json = context.serialize(value, value.getClass()).getAsJsonObject();
            json.addProperty("record", value.getClass().getSimpleName());
            return json;
        };
        JsonDeserializer<NodeValue> readValue = (json, type, context) -> {
            String name = json.getAsJsonObject().get("record").getAsString();
            for (Class<?> record : NodeValue.class.getPermittedSubclasses()) {
                if (record.getSimpleName().equals(name)) {
                    return context.deserialize(json, record);
                }
            }
            throw new JsonParseException("Unknown node value " + name);
        };
        return new GsonBuilder()
                .registerTypeAdapter(TextureData.class, writeImage).registerTypeAdapter(TextureData.class, readImage)
                .registerTypeAdapter(NodeValue.class, writeValue).registerTypeAdapter(NodeValue.class, readValue)
                .create();
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private interface Checksum {
        String get();
    }

    private static JsonObject wrap(JsonObject content, String checksum) {
        content.addProperty(CHECKSUM, checksum);
        JsonObject extras = new JsonObject();
        extras.add(KEY, content);
        return extras;
    }

    private static JsonObject unwrap(JsonObject owner, Checksum expected) {
        if (!owner.has("extras") || !owner.get("extras").isJsonObject()
                || !(owner.getAsJsonObject("extras").get(KEY) instanceof JsonObject content)) {
            return null;
        }
        boolean fits = content.has(CHECKSUM) && Objects.equals(content.get(CHECKSUM).getAsString(), expected.get());
        return fits ? content : null;
    }

    private static String checksum(JsonObject json) {
        return checksum(json.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String checksum(float[] numbers) {
        return checksum(bytes(numbers));
    }

    private static String checksum(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return Long.toHexString(crc.getValue());
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new JsonParseException("The shape makes no sense");
        }
    }

    /** Long arrays are written as Base64, which is shorter and faster than decimal numbers. */
    private static GsonBuilder arrays() {
        JsonSerializer<float[]> writeFloats = (numbers, type, context) -> base64(bytes(numbers));
        JsonDeserializer<float[]> readFloats = (json, type, context) -> {
            ByteBuffer data = littleEndian(Base64.getDecoder().decode(json.getAsString()));
            float[] numbers = new float[data.remaining() / 4];
            data.asFloatBuffer().get(numbers);
            return numbers;
        };
        JsonSerializer<int[]> writeInts = (numbers, type, context) -> base64(bytes(numbers));
        JsonDeserializer<int[]> readInts = (json, type, context) -> {
            ByteBuffer data = littleEndian(Base64.getDecoder().decode(json.getAsString()));
            int[] numbers = new int[data.remaining() / 4];
            data.asIntBuffer().get(numbers);
            return numbers;
        };
        return new GsonBuilder()
                .registerTypeAdapter(float[].class, writeFloats).registerTypeAdapter(float[].class, readFloats)
                .registerTypeAdapter(int[].class, writeInts).registerTypeAdapter(int[].class, readInts);
    }

    private static JsonPrimitive base64(byte[] bytes) {
        return new JsonPrimitive(Base64.getEncoder().encodeToString(bytes));
    }

    static byte[] bytes(float[] numbers) {
        ByteBuffer data = littleEndian(new byte[numbers.length * 4]);
        data.asFloatBuffer().put(numbers);
        return data.array();
    }

    static byte[] bytes(int[] numbers) {
        ByteBuffer data = littleEndian(new byte[numbers.length * 4]);
        data.asIntBuffer().put(numbers);
        return data.array();
    }

    private static ByteBuffer littleEndian(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }
}
