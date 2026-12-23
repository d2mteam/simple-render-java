package com.simplerender.importer.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.UvTransform;
import com.simplerender.math.Vector3f;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns glTF materials into {@link MaterialData}.
 *
 * <p>Materials and decoded images are cached, so primitives sharing a material (or
 * materials sharing an image) share the same objects, and the renderer uploads them once.
 */
final class GltfMaterialLoader {
    private static final Logger logger = LoggerFactory.getLogger(GltfMaterialLoader.class);

    private record ImageKey(int imageIndex, TextureColorSpace colorSpace) {
    }

    private final GltfDocument document;
    private final Map<Integer, MaterialData> materials = new HashMap<>();
    private final Map<ImageKey, TextureData> images = new HashMap<>();

    GltfMaterialLoader(GltfDocument document) {
        this.document = document;
    }

    /** The material at {@code index}; if there is none, the default material of the glTF specification. */
    MaterialData load(int index) {
        return materials.computeIfAbsent(index, this::read);
    }

    private MaterialData read(int index) {
        JsonObject found = document.object("materials", index);
        // Without a material: white, fully metallic and rough, as every property has its default.
        JsonObject material = found != null ? found : new JsonObject();
        JsonObject pbr = material.has("pbrMetallicRoughness")
                ? material.getAsJsonObject("pbrMetallicRoughness")
                : new JsonObject();
        float[] base = floats(pbr, "baseColorFactor", 1, 1, 1, 1);
        float[] emissive = floats(material, "emissiveFactor", 0, 0, 0);
        TextureSlot baseColorTexture = texture(pbr, "baseColorTexture", TextureColorSpace.SRGB);
        TextureSlot metallicRoughness = texture(pbr, "metallicRoughnessTexture", TextureColorSpace.LINEAR);
        TextureSlot emissiveTexture = texture(material, "emissiveTexture", TextureColorSpace.SRGB);
        JsonObject emissiveStrength = extension(material, "KHR_materials_emissive_strength");

        MaterialData result = MaterialData.DEFAULT.with(m -> {
            m.baseColor = new Vector3f(base[0], base[1], base[2]);
            m.opacity = base[3];
            m.metallic = floats(pbr, "metallicFactor", 1)[0];
            m.roughness = floats(pbr, "roughnessFactor", 1)[0];
            m.emissiveColor = new Vector3f(emissive[0], emissive[1], emissive[2]);
            m.emissiveStrength = emissiveStrength == null ? 1.0f : floats(emissiveStrength, "emissiveStrength", 1)[0];
            m.normalStrength = number(material, "normalTexture", "scale", 1);
            m.occlusionStrength = number(material, "occlusionTexture", "strength", 1);
            m.alphaMode = MaterialData.AlphaMode.parse(
                    material.has("alphaMode") ? material.get("alphaMode").getAsString() : null);
            m.alphaCutoff = floats(material, "alphaCutoff", 0.5f)[0];
            m.doubleSided = material.has("doubleSided") && material.get("doubleSided").getAsBoolean();
        });
        result = result
                .withTexture(TextureMap.BASE_COLOR, baseColorTexture)
                .withTexture(TextureMap.METALLIC, channel(metallicRoughness, TextureSlot.Channel.BLUE))
                .withTexture(TextureMap.ROUGHNESS, channel(metallicRoughness, TextureSlot.Channel.GREEN))
                .withTexture(TextureMap.NORMAL, texture(material, "normalTexture", TextureColorSpace.LINEAR))
                .withTexture(TextureMap.OCCLUSION, texture(material, "occlusionTexture", TextureColorSpace.LINEAR))
                .withTexture(TextureMap.EMISSIVE, emissiveTexture);

        // KHR_materials_unlit: the colour should ignore lighting. The renderer has no unlit
        // mode, so show the base colour as emission (added after lighting) instead.
        if (extension(material, "KHR_materials_unlit") != null) {
            result = result.with(m -> {
                m.emissiveColor = m.baseColor;
                m.emissiveStrength = 1.0f;
                m.baseColor = Vector3f.ZERO;
                m.metallic = 0.0f;
                m.roughness = 1.0f;
            });
            result = result.withTexture(TextureMap.EMISSIVE, baseColorTexture)
                    .withTexture(TextureMap.BASE_COLOR, null);
        }
        return result;
    }

    /** The object {@code owner.extensions[name]}, or {@code null}. */
    private static JsonObject extension(JsonObject owner, String name) {
        JsonObject extensions = owner.has("extensions") ? owner.getAsJsonObject("extensions") : null;
        return extensions != null && extensions.has(name) ? extensions.getAsJsonObject(name) : null;
    }

    /** {@code owner[child][name]} as a number, for the extra settings of a texture reference. */
    private static float number(JsonObject owner, String child, String name, float fallback) {
        return owner.has(child) ? floats(owner.getAsJsonObject(child), name, fallback)[0] : fallback;
    }

    private static TextureSlot channel(TextureSlot slot, TextureSlot.Channel channel) {
        return slot == null ? null : slot.withChannel(channel);
    }

    /** A number or an array of numbers, or {@code defaults} if the property is missing. */
    private static float[] floats(JsonObject owner, String name, float... defaults) {
        if (!owner.has(name)) {
            return defaults;
        }
        if (!owner.get(name).isJsonArray()) {
            return new float[] { owner.get(name).getAsFloat() };
        }
        JsonArray array = owner.getAsJsonArray(name);
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }

    /** Reads a texture reference such as {@code owner.normalTexture}, or returns {@code null}. */
    private TextureSlot texture(JsonObject owner, String name, TextureColorSpace colorSpace) {
        if (!owner.has(name)) {
            return null;
        }
        JsonObject info = owner.getAsJsonObject(name);
        int index = GltfDocument.intOr(info, "index", -1);
        JsonObject texture = document.object("textures", index);
        if (texture == null || !texture.has("source")) {
            logger.warn("Texture {} has no image", index);
            return null;
        }
        TextureData image = image(texture.get("source").getAsInt(), colorSpace);
        if (image == null) {
            return null;
        }
        SamplerData sampler = texture.has("sampler") ? sampler(texture.get("sampler").getAsInt()) : null;
        TextureSlot slot = TextureSlot.of(image).withSampler(sampler)
                .withTexCoord(GltfDocument.intOr(info, "texCoord", 0));
        JsonObject transform = extension(info, "KHR_texture_transform");
        if (transform == null) {
            return slot;
        }
        float[] offset = floats(transform, "offset", 0, 0);
        float[] scale = floats(transform, "scale", 1, 1);
        float rotationDegrees = (float) Math.toDegrees(floats(transform, "rotation", 0)[0]);
        return slot.withUvTransform(new UvTransform(offset[0], offset[1], scale[0], scale[1], rotationDegrees))
                .withTexCoord(GltfDocument.intOr(transform, "texCoord", slot.texCoord()));
    }

    private SamplerData sampler(int index) {
        JsonObject sampler = document.object("samplers", index);
        if (sampler == null) {
            logger.warn("Sampler {} does not exist", index);
            return null;
        }
        return new SamplerData(
                GltfDocument.intOr(sampler, "minFilter", SamplerData.LINEAR_MIPMAP_LINEAR),
                GltfDocument.intOr(sampler, "magFilter", SamplerData.LINEAR),
                GltfDocument.intOr(sampler, "wrapS", SamplerData.REPEAT),
                GltfDocument.intOr(sampler, "wrapT", SamplerData.REPEAT));
    }

    private TextureData image(int index, TextureColorSpace colorSpace) {
        ImageKey key = new ImageKey(index, colorSpace);
        if (!images.containsKey(key)) {
            images.put(key, decodeImage(index, colorSpace)); // caches failures (null) too
        }
        return images.get(key);
    }

    private TextureData decodeImage(int index, TextureColorSpace colorSpace) {
        JsonObject image = document.object("images", index);
        try {
            byte[] bytes;
            if (image != null && image.has("uri")) {
                bytes = document.readUri(image.get("uri").getAsString());
            } else if (image != null && image.has("bufferView")) {
                bytes = document.bufferViewBytes(image.get("bufferView").getAsInt());
            } else {
                logger.warn("Image {} has neither a uri nor a bufferView", index);
                return null;
            }
            return TextureData.decode(bytes, colorSpace);
        } catch (Exception e) {
            logger.warn("Could not load image {} of {}: {}", index, document.name(), e.toString());
            return null;
        }
    }
}
