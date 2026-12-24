package com.simplerender.importer.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simplerender.asset.TextureData;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.TreeSet;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** A GLB file being put together: the counterpart of {@link GltfDocument}. */
final class GltfWriter {
    static final int ARRAY_BUFFER = 34962;
    static final int ELEMENT_ARRAY_BUFFER = 34963;
    private static final int UNSIGNED_SHORT = 5123;
    private static final int UNSIGNED_INT = 5125;
    private static final int FLOAT = 5126;

    private final JsonObject root = new JsonObject();
    private final ByteArrayOutputStream binary = new ByteArrayOutputStream();
    private final TreeSet<String> extensions = new TreeSet<>();
    private final Map<TextureData, Integer> images = new IdentityHashMap<>();
    private final Map<JsonObject, Integer> sharedItems = new HashMap<>(); // textures and samplers

    GltfWriter(String generator) {
        JsonObject asset = new JsonObject();
        asset.addProperty("version", "2.0");
        asset.addProperty("generator", generator);
        root.add("asset", asset);
    }

    JsonObject root() {
        return root;
    }

    /** Adds an item to one of the lists of the file, such as {@code meshes}, and returns its number. */
    int add(String list, JsonObject item) {
        if (!root.has(list)) {
            root.add(list, new JsonArray());
        }
        root.getAsJsonArray(list).add(item);
        return root.getAsJsonArray(list).size() - 1;
    }

    /** Puts a node into another one; both are numbers from {@link #add}. */
    void addChild(int parent, int child) {
        JsonObject node = root.getAsJsonArray("nodes").get(parent).getAsJsonObject();
        if (!node.has("children")) {
            node.add("children", new JsonArray());
        }
        node.getAsJsonArray("children").add(child);
    }

    /** Like {@link #add}, but an item that is already there is used again. */
    int addShared(String list, JsonObject item) {
        return sharedItems.computeIfAbsent(item, i -> add(list, i));
    }

    /** Sets {@code owner.extensions[name]}. */
    void extend(JsonObject owner, String name, JsonObject extension) {
        if (!owner.has("extensions")) {
            owner.add("extensions", new JsonObject());
        }
        owner.getAsJsonObject("extensions").add(name, extension);
        extensions.add(name);
    }

    // ---- Binary data ------------------------------------------------------------------------

    /** @param size how many numbers belong to one vertex */
    int addFloats(float[] numbers, int size) {
        JsonObject accessor = new JsonObject();
        accessor.addProperty("bufferView", addBytes(GltfExtras.bytes(numbers), ARRAY_BUFFER));
        accessor.addProperty("componentType", FLOAT);
        accessor.addProperty("count", numbers.length / size);
        accessor.addProperty("type", "VEC" + size);
        return add("accessors", accessor);
    }

    /**
     * Numbers that are not vertex attributes, such as key times and matrices.
     *
     * @param size   how many belong to one element: 1, 3, 4 or 16
     * @param bounds whether the smallest and largest are written too; only for a size of 1
     */
    int addData(float[] numbers, int size, boolean bounds) {
        JsonObject accessor = new JsonObject();
        accessor.addProperty("bufferView", addBytes(GltfExtras.bytes(numbers), 0));
        accessor.addProperty("componentType", FLOAT);
        accessor.addProperty("count", numbers.length / size);
        accessor.addProperty("type", size == 1 ? "SCALAR" : size == 16 ? "MAT4" : "VEC" + size);
        if (bounds) {
            JsonArray min = new JsonArray();
            JsonArray max = new JsonArray();
            float low = numbers[0];
            float high = numbers[0];
            for (float number : numbers) {
                low = Math.min(low, number);
                high = Math.max(high, number);
            }
            min.add(low);
            max.add(high);
            accessor.add("min", min);
            accessor.add("max", max);
        }
        return add("accessors", accessor);
    }

    /** Vertex attributes of four small whole numbers each, such as joints. */
    int addShorts(int[] numbers) {
        ByteBuffer data = ByteBuffer.allocate(numbers.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int number : numbers) {
            data.putShort((short) number);
        }
        JsonObject accessor = new JsonObject();
        accessor.addProperty("bufferView", addBytes(data.array(), ARRAY_BUFFER));
        accessor.addProperty("componentType", UNSIGNED_SHORT);
        accessor.addProperty("count", numbers.length / 4);
        accessor.addProperty("type", "VEC4");
        return add("accessors", accessor);
    }

    /** Positions also need their bounds. */
    int addPositions(float[] positions) {
        int number = addFloats(positions, 3);
        JsonArray min = new JsonArray();
        JsonArray max = new JsonArray();
        for (int axis = 0; axis < 3; axis++) {
            float low = Float.POSITIVE_INFINITY;
            float high = Float.NEGATIVE_INFINITY;
            for (int i = axis; i < positions.length; i += 3) {
                low = Math.min(low, positions[i]);
                high = Math.max(high, positions[i]);
            }
            min.add(low);
            max.add(high);
        }
        JsonObject accessor = root.getAsJsonArray("accessors").get(number).getAsJsonObject();
        accessor.add("min", min);
        accessor.add("max", max);
        return number;
    }

    int addIndices(int[] indices) {
        JsonObject accessor = new JsonObject();
        accessor.addProperty("bufferView", addBytes(GltfExtras.bytes(indices), ELEMENT_ARRAY_BUFFER));
        accessor.addProperty("componentType", UNSIGNED_INT);
        accessor.addProperty("count", indices.length);
        accessor.addProperty("type", "SCALAR");
        return add("accessors", accessor);
    }

    /** @param target what the GPU uses it for, or 0 */
    int addBytes(byte[] bytes, int target) {
        while (binary.size() % 4 != 0) {
            binary.write(0);
        }
        JsonObject view = new JsonObject();
        view.addProperty("buffer", 0);
        view.addProperty("byteOffset", binary.size());
        view.addProperty("byteLength", bytes.length);
        if (target != 0) {
            view.addProperty("target", target);
        }
        binary.writeBytes(bytes);
        return add("bufferViews", view);
    }

    // ---- Images -----------------------------------------------------------------------------

    /** Adds a picture as PNG; the same one is only written once. */
    int addImage(TextureData image) {
        Integer known = images.get(image);
        if (known != null) {
            return known;
        }
        JsonObject json = new JsonObject();
        json.addProperty("name", "image " + images.size());
        json.addProperty("mimeType", "image/png");
        json.addProperty("bufferView", addBytes(png(image), 0));
        images.put(image, add("images", json));
        return images.get(image);
    }

    String imageName(TextureData image) {
        return root.getAsJsonArray("images").get(addImage(image)).getAsJsonObject().get("name").getAsString();
    }

    private static byte[] png(TextureData image) {
        byte[] rgba = image.rgba();
        boolean opaque = true;
        for (int i = 3; i < rgba.length; i += 4) {
            opaque &= rgba[i] == (byte) 255;
        }
        int channels = opaque ? 3 : 4;
        byte[] samples = new byte[rgba.length / 4 * channels];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = rgba[i / channels * 4 + i % channels];
        }
        BufferedImage picture = new BufferedImage(image.width(), image.height(),
                opaque ? BufferedImage.TYPE_3BYTE_BGR : BufferedImage.TYPE_4BYTE_ABGR);
        // The raster takes the numbers as they are, in the order red, green, blue, alpha.
        picture.getRaster().setDataElements(0, 0, image.width(), image.height(), samples);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(file)) {
            ImageIO.write(picture, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file.toByteArray();
    }

    // ---- File -------------------------------------------------------------------------------

    /** Writes the file. An older one is only replaced once the new one is complete. */
    void save(Path file) throws IOException {
        if (!extensions.isEmpty()) {
            JsonArray used = new JsonArray();
            extensions.forEach(used::add);
            root.add("extensionsUsed", used);
        }
        byte[] data = padded(binary.toByteArray(), (byte) 0);
        if (data.length > 0) { // glTF does not allow an empty buffer
            JsonObject buffer = new JsonObject();
            buffer.addProperty("byteLength", data.length);
            add("buffers", buffer);
        }
        byte[] json = padded(root.toString().getBytes(StandardCharsets.UTF_8), (byte) ' ');

        int headers = data.length > 0 ? 28 : 20;
        ByteBuffer glb = ByteBuffer.allocate(Math.addExact(Math.addExact(headers, json.length), data.length))
                .order(ByteOrder.LITTLE_ENDIAN);
        glb.putInt(GltfDocument.GLB_MAGIC).putInt(2).putInt(glb.capacity());
        glb.putInt(json.length).putInt(GltfDocument.CHUNK_JSON).put(json);
        if (data.length > 0) {
            glb.putInt(data.length).putInt(GltfDocument.CHUNK_BIN).put(data);
        }

        Path target = file.toAbsolutePath();
        Path unfinished = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.write(unfinished, glb.array());
            Files.move(unfinished, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(unfinished);
        }
    }

    private static byte[] padded(byte[] bytes, byte filler) {
        byte[] padded = Arrays.copyOf(bytes, (bytes.length + 3) / 4 * 4);
        Arrays.fill(padded, bytes.length, padded.length, filler);
        return padded;
    }
}
