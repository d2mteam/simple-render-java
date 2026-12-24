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
import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.math.Vector3f;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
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

    /** @param scale of the node, for a material with a volume, whose thickness grows with it; else 1 */
    private record MaterialKey(int index, float scale) {
    }

    private record ImageKey(int imageIndex, TextureColorSpace colorSpace) {
    }

    private final GltfDocument document;
    private final Map<MaterialKey, MaterialData> materials = new HashMap<>();
    private final Map<ImageKey, TextureData> images = new HashMap<>();

    GltfMaterialLoader(GltfDocument document) {
        this.document = document;
    }

    /**
     * The material at {@code index}; if there is none, the default material of the glTF specification.
     *
     * @param scale how much the node enlarges the mesh that has the material
     */
    MaterialData load(int index, float scale) {
        JsonObject material = document.object("materials", index);
        boolean volume = material != null && extension(material, "KHR_materials_volume") != null;
        return materials.computeIfAbsent(new MaterialKey(index, volume ? scale : 1.0f), this::read);
    }

    private MaterialData read(MaterialKey key) {
        JsonObject found = document.object("materials", key.index());
        // Without a material: white, fully metallic and rough, as every property has its default.
        JsonObject material = found != null ? found : new JsonObject();
        MaterialData saved = savedHere(material);
        if (saved != null) {
            return saved;
        }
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
                m.specular = 0.0f;
            });
            return result.withTexture(TextureMap.EMISSIVE, baseColorTexture).withTexture(TextureMap.BASE_COLOR, null);
        }
        return withPrincipledExtensions(result, material, key.scale());
    }

    /** The complete material, if this editor has saved it, or {@code null}. */
    private MaterialData savedHere(JsonObject material) {
        try {
            return GltfExtras.material(material, this::imageNamed);
        } catch (RuntimeException e) {
            logger.warn("Could not read the extra values of a material; the standard ones are used", e);
            return null;
        }
    }

    private TextureData imageNamed(String name, TextureColorSpace colorSpace) {
        JsonArray all = GltfDocument.array(document.root(), "images");
        for (int i = 0; i < all.size(); i++) {
            JsonObject image = all.get(i).getAsJsonObject();
            if (image.has("name") && image.get("name").getAsString().equals(name)) {
                return image(i, colorSpace);
            }
        }
        return null;
    }

    /**
     * Adds the values of the extensions that a principled material has as well. It has no textures for them,
     * but its nodes can, so a material with such textures gets nodes.
     */
    private MaterialData withPrincipledExtensions(MaterialData basic, JsonObject material, float scale) {
        JsonObject specular = extensionOrEmpty(material, "KHR_materials_specular");
        JsonObject sheen = extensionOrEmpty(material, "KHR_materials_sheen");
        JsonObject clearcoat = extensionOrEmpty(material, "KHR_materials_clearcoat");
        JsonObject anisotropy = extensionOrEmpty(material, "KHR_materials_anisotropy");
        JsonObject transmission = extensionOrEmpty(material, "KHR_materials_transmission");
        float ior = floats(extensionOrEmpty(material, "KHR_materials_ior"), "ior", 1.5f)[0];
        float[] specularColor = floats(specular, "specularColorFactor", 1, 1, 1);
        float[] sheenColor = floats(sheen, "sheenColorFactor", 0, 0, 0);

        MaterialData values = basic.with(m -> {
            // 0 is a special value of glTF that nothing here can show; 1.5 is what most things have.
            m.ior = ior >= 1.0f ? ior : 1.5f;
            float brightness = 0.2126f * specularColor[0] + 0.7152f * specularColor[1] + 0.0722f * specularColor[2];
            m.specular = Math.min(floats(specular, "specularFactor", 1)[0] * brightness / 2, 1.0f);
            m.transmission = Math.clamp(floats(transmission, "transmissionFactor", 0)[0], 0.0f, 1.0f);
            if (m.transmission > 0.0f) {
                m.baseColor = attenuated(m.baseColor, extensionOrEmpty(material, "KHR_materials_volume"), scale);
            }
            m.sheen = sheenColor[0] + sheenColor[1] + sheenColor[2] > 0.0f ? 1.0f : 0.0f;
            if (m.sheen > 0.0f) {
                m.sheenColor = new Vector3f(sheenColor[0], sheenColor[1], sheenColor[2]);
                m.sheenRoughness = floats(sheen, "sheenRoughnessFactor", 0)[0];
            }
            m.clearcoat = floats(clearcoat, "clearcoatFactor", 0)[0];
            if (m.clearcoat > 0.0f) {
                m.clearcoatRoughness = floats(clearcoat, "clearcoatRoughnessFactor", 0)[0];
            }
            setAnisotropy(m, Math.clamp(floats(anisotropy, "anisotropyStrength", 0)[0], 0.0f, 1.0f));
            m.anisotropicRotation = (float) Math.toDegrees(floats(anisotropy, "anisotropyRotation", 0)[0]);
        });

        Map<String, TextureSlot> textures = new LinkedHashMap<>(); // by the node input they are for
        textures.put("Specular",
                channel(texture(specular, "specularTexture", TextureColorSpace.SRGB), TextureSlot.Channel.ALPHA));
        if (values.sheen() > 0.0f) {
            textures.put("Sheen Tint", texture(sheen, "sheenColorTexture", TextureColorSpace.SRGB));
            textures.put("Sheen Roughness", channel(
                    texture(sheen, "sheenRoughnessTexture", TextureColorSpace.SRGB), TextureSlot.Channel.ALPHA));
        }
        if (values.clearcoat() > 0.0f) {
            textures.put("Clearcoat",
                    channel(texture(clearcoat, "clearcoatTexture", TextureColorSpace.LINEAR), TextureSlot.Channel.RED));
            TextureSlot roughness = texture(clearcoat, "clearcoatRoughnessTexture", TextureColorSpace.LINEAR);
            textures.put("Clearcoat Roughness", channel(roughness, TextureSlot.Channel.GREEN));
        }
        if (values.transmission() > 0.0f) {
            textures.put("Transmission", channel(
                    texture(transmission, "transmissionTexture", TextureColorSpace.LINEAR), TextureSlot.Channel.RED));
        }
        if (values.anisotropic() > 0.0f) {
            TextureSlot directions = texture(anisotropy, "anisotropyTexture", TextureColorSpace.LINEAR);
            textures.put("Anisotropic", channel(directions, TextureSlot.Channel.BLUE));
            textures.put("Anisotropic Rotation", directions);
        }
        textures.values().removeIf(Objects::isNull);
        return textures.isEmpty() ? values : values.with(m -> m.nodes = MaterialNodes.fromMaterial(values, textures));
    }

    /**
     * A {@code KHR_materials_volume} colours light on its way through the object. Here the base colour does that,
     * as if all light went equally far: the thickness of the volume, on average if a texture gives it.
     */
    private Vector3f attenuated(Vector3f color, JsonObject volume, float scale) {
        float distance = floats(volume, "attenuationDistance", Float.POSITIVE_INFINITY)[0];
        TextureSlot thickness = texture(volume, "thicknessTexture", TextureColorSpace.LINEAR);
        float length = floats(volume, "thicknessFactor", 0)[0] * (thickness == null ? 1.0f : meanGreen(thickness));
        float times = distance > 0.0f ? length * scale / distance : 0.0f; // the distance is in the scene
        float[] tint = floats(volume, "attenuationColor", 1, 1, 1);
        return new Vector3f(color.x() * (float) Math.pow(tint[0], times), color.y() * (float) Math.pow(tint[1], times),
                color.z() * (float) Math.pow(tint[2], times));
    }

    /** The average of the green channel, 0 to 1. */
    private static float meanGreen(TextureSlot slot) {
        byte[] pixels = slot.texture().rgba();
        long sum = 0;
        for (int i = 1; i < pixels.length; i += 4) {
            sum += pixels[i] & 0xFF;
        }
        return sum / (255.0f * (pixels.length / 4));
    }

    /**
     * glTF makes highlights longer; Disney's model also makes them narrower, and at most ten times as long as
     * wide. So the same highlight has another roughness there, which can only be worked out without a texture.
     */
    private static void setAnisotropy(MaterialData.Draft m, float strength) {
        m.anisotropic = strength;
        if (strength > 0.0f && !m.textures.containsKey(TextureMap.ROUGHNESS)) {
            float across = Math.max(m.roughness * m.roughness, 0.002f);
            float along = across + (1.0f - across) * strength * strength;
            m.anisotropic = Math.min((1.0f - across / along) / 0.9f, 1.0f);
            m.roughness = (float) Math.pow(across * along, 0.25);
        }
    }

    private static JsonObject extensionOrEmpty(JsonObject owner, String name) {
        JsonObject found = extension(owner, name);
        return found != null ? found : new JsonObject();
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
