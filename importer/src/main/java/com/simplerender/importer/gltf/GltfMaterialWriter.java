package com.simplerender.importer.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.TextureSlot.Channel;
import com.simplerender.asset.UvTransform;
import com.simplerender.math.Vector3f;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Turns {@link MaterialData} into glTF materials: the counterpart of {@link GltfMaterialLoader}. glTF has no nodes
 * and no subsurface value; those are only in the {@link GltfExtras}, and other programs see the plain values.
 */
final class GltfMaterialWriter {
    private final GltfWriter file;
    private final Map<MaterialData, Integer> written = new HashMap<>();
    private final Map<List<TextureSlot>, TextureSlot> merged = new HashMap<>();

    GltfMaterialWriter(GltfWriter file) {
        this.file = file;
    }

    /** The number of the material in the file. */
    int add(MaterialData material) {
        return written.computeIfAbsent(material, m -> {
            JsonObject json = standard(m);
            json.add("extras", GltfExtras.ofMaterial(m, json, file::imageName));
            return file.add("materials", json);
        });
    }

    private JsonObject standard(MaterialData m) {
        JsonObject json = new JsonObject();
        JsonObject pbr = new JsonObject();
        json.add("pbrMetallicRoughness", pbr);
        JsonArray base = color(m.baseColor());
        base.add(unit(m.opacity()));
        pbr.add("baseColorFactor", base);
        pbr.addProperty("metallicFactor", unit(m.metallic()));
        pbr.addProperty("roughnessFactor", unit(m.roughness()));
        addTexture(pbr, "baseColorTexture", baseColorTexture(m));
        addTexture(pbr, "metallicRoughnessTexture", metallicRoughnessTexture(m));

        addTexture(json, "normalTexture", m.texture(TextureMap.NORMAL).orElse(null));
        if (json.has("normalTexture")) {
            json.getAsJsonObject("normalTexture").addProperty("scale", m.normalStrength());
        }
        TextureSlot occlusion = m.texture(TextureMap.OCCLUSION).orElse(null);
        addTexture(json, "occlusionTexture", occlusion == null || occlusion.channel() == Channel.RED ? occlusion
                : merge(occlusion, null, null, null));
        if (json.has("occlusionTexture")) {
            json.getAsJsonObject("occlusionTexture").addProperty("strength", unit(m.occlusionStrength()));
        }
        addEmission(json, m);

        json.addProperty("alphaMode", m.alphaMode().name());
        if (m.alphaMode() == AlphaMode.MASK) {
            json.addProperty("alphaCutoff", m.alphaCutoff());
        }
        json.addProperty("doubleSided", m.doubleSided());
        addAnisotropy(json, pbr, m);
        addSpecular(json, m);
        addTransmission(json, m);
        if (m.sheen() > 0.0f) {
            JsonObject sheen = new JsonObject();
            sheen.add("sheenColorFactor", color(m.sheenColor().scale(m.sheen())));
            sheen.addProperty("sheenRoughnessFactor", unit(m.sheenRoughness()));
            file.extend(json, "KHR_materials_sheen", sheen);
        }
        if (m.clearcoat() > 0.0f) {
            JsonObject clearcoat = new JsonObject();
            clearcoat.addProperty("clearcoatFactor", unit(m.clearcoat()));
            clearcoat.addProperty("clearcoatRoughnessFactor", unit(m.clearcoatRoughness()));
            file.extend(json, "KHR_materials_clearcoat", clearcoat);
        }
        return json;
    }

    // ---- Values -----------------------------------------------------------------------------

    private void addEmission(JsonObject json, MaterialData m) {
        if (m.emissiveStrength() <= 0.0f) {
            return;
        }
        // The colour must not be brighter than 1; the strength takes the rest.
        Vector3f color = m.emissiveColor();
        float brightest = Math.max(1.0f, Math.max(color.x(), Math.max(color.y(), color.z())));
        json.add("emissiveFactor", color(color.scale(1.0f / brightest)));
        addTexture(json, "emissiveTexture", m.texture(TextureMap.EMISSIVE).orElse(null));
        if (m.emissiveStrength() * brightest != 1.0f) {
            JsonObject strength = new JsonObject();
            strength.addProperty("emissiveStrength", m.emissiveStrength() * brightest);
            file.extend(json, "KHR_materials_emissive_strength", strength);
        }
    }

    /** The reverse of {@code GltfMaterialLoader.setAnisotropy}. */
    private void addAnisotropy(JsonObject json, JsonObject pbr, MaterialData m) {
        if (m.anisotropic() <= 0.0f) {
            return;
        }
        float strength = unit(m.anisotropic());
        if (m.texture(TextureMap.ROUGHNESS).isEmpty()) {
            float aspect = (float) Math.sqrt(1.0f - 0.9f * strength);
            float across = Math.max(m.roughness() * m.roughness() * aspect, 0.002f);
            float along = Math.clamp(m.roughness() * m.roughness() / aspect, across, 1.0f);
            strength = across < 1.0f ? (float) Math.sqrt((along - across) / (1.0f - across)) : 0.0f;
            pbr.addProperty("roughnessFactor", unit((float) Math.sqrt(across)));
        }
        JsonObject anisotropy = new JsonObject();
        anisotropy.addProperty("anisotropyStrength", unit(strength));
        anisotropy.addProperty("anisotropyRotation", (float) Math.toRadians(m.anisotropicRotation()));
        file.extend(json, "KHR_materials_anisotropy", anisotropy);
    }

    private void addTransmission(JsonObject json, MaterialData m) {
        if (m.transmission() > 0.0f) {
            JsonObject transmission = new JsonObject();
            transmission.addProperty("transmissionFactor", unit(m.transmission()));
            file.extend(json, "KHR_materials_transmission", transmission);
        }
        if (m.ior() != 1.5f) {
            JsonObject ior = new JsonObject();
            ior.addProperty("ior", m.ior());
            file.extend(json, "KHR_materials_ior", ior);
        }
    }

    /** glTF counts from what the index of refraction says, which is 0.5 here. */
    private void addSpecular(JsonObject json, MaterialData m) {
        if (m.specular() == 0.5f && m.specularTint() == 0.0f) {
            return;
        }
        float factor = m.specular() * 2.0f;
        Vector3f base = m.baseColor();
        float brightness = 0.2126f * base.x() + 0.7152f * base.y() + 0.0722f * base.z();
        Vector3f hue = brightness > 0.0f ? base.scale(1.0f / brightness) : Vector3f.ONE;
        Vector3f tint = Vector3f.ONE.scale(1.0f - m.specularTint()).add(hue.scale(m.specularTint()))
                .scale(Math.max(factor, 1.0f));
        JsonObject specular = new JsonObject();
        specular.addProperty("specularFactor", unit(factor));
        JsonArray color = new JsonArray(); // may be more than 1
        color.add(tint.x());
        color.add(tint.y());
        color.add(tint.z());
        specular.add("specularColorFactor", color);
        file.extend(json, "KHR_materials_specular", specular);
    }

    private static JsonArray color(Vector3f color) {
        JsonArray array = new JsonArray();
        array.add(unit(color.x()));
        array.add(unit(color.y()));
        array.add(unit(color.z()));
        return array;
    }

    private static float unit(float value) {
        return Math.clamp(value, 0.0f, 1.0f);
    }

    // ---- Textures ---------------------------------------------------------------------------

    /** glTF keeps the opacity in the alpha channel of the base colour. */
    private TextureSlot baseColorTexture(MaterialData m) {
        TextureSlot color = m.texture(TextureMap.BASE_COLOR).orElse(null);
        TextureSlot alpha = m.texture(TextureMap.ALPHA).orElse(null);
        if (alpha == null || m.alphaMode() == AlphaMode.OPAQUE) {
            return color;
        }
        return merge(withChannel(color, Channel.RED), withChannel(color, Channel.GREEN),
                withChannel(color, Channel.BLUE), alpha);
    }

    /** glTF wants both in one image: roughness in green, metallic in blue. */
    private TextureSlot metallicRoughnessTexture(MaterialData m) {
        TextureSlot metallic = m.texture(TextureMap.METALLIC).orElse(null);
        TextureSlot roughness = m.texture(TextureMap.ROUGHNESS).orElse(null);
        boolean isOneImage = metallic != null && roughness != null && metallic.texture() == roughness.texture()
                && metallic.channel() == Channel.BLUE && roughness.channel() == Channel.GREEN;
        return isOneImage || metallic == null && roughness == null ? roughness
                : merge(null, roughness, metallic, null);
    }

    private static TextureSlot withChannel(TextureSlot slot, Channel channel) {
        return slot == null ? null : slot.withChannel(channel);
    }

    /**
     * One image whose channels are read from up to four others; missing ones are white. It lies on the surface as
     * the first of them does, because glTF has only one place for all.
     */
    private TextureSlot merge(TextureSlot red, TextureSlot green, TextureSlot blue, TextureSlot alpha) {
        TextureSlot[] sources = { red, green, blue, alpha };
        return merged.computeIfAbsent(Arrays.asList(sources), key -> {
            List<TextureSlot> found = Stream.of(sources).filter(Objects::nonNull).toList();
            int width = found.stream().mapToInt(slot -> slot.texture().width()).max().orElseThrow();
            int height = found.stream().mapToInt(slot -> slot.texture().height()).max().orElseThrow();
            byte[] rgba = new byte[width * height * 4];
            Arrays.fill(rgba, (byte) 255);
            for (int channel = 0; channel < 4; channel++) {
                if (sources[channel] != null) {
                    multiplyChannel(sources[channel], rgba, channel, width, height);
                }
            }
            if (red != null && alpha != null) { // the image of the base colour may have holes of its own
                multiplyChannel(red.withChannel(Channel.ALPHA), rgba, 3, width, height);
            }
            TextureSlot first = found.getFirst();
            TextureData image = new TextureData(width, height, rgba,
                    red == null ? TextureColorSpace.LINEAR : red.texture().colorSpace());
            return new TextureSlot(image, first.sampler(), first.texCoord(), first.uvTransform(), null, null);
        });
    }

    private static void multiplyChannel(TextureSlot source, byte[] target, int channel, int width, int height) {
        TextureData image = source.texture();
        byte[] pixels = image.rgba();
        for (int y = 0; y < height; y++) {
            int row = y * image.height() / height * image.width();
            for (int x = 0; x < width; x++) {
                int at = (y * width + x) * 4 + channel;
                int factor = pixels[(row + x * image.width() / width) * 4 + source.channel().ordinal()] & 0xFF;
                target[at] = (byte) (((target[at] & 0xFF) * factor + 127) / 255);
            }
        }
    }

    private void addTexture(JsonObject owner, String name, TextureSlot slot) {
        if (slot == null) {
            return;
        }
        JsonObject sampler = new JsonObject();
        sampler.addProperty("magFilter", slot.sampler().magFilter());
        sampler.addProperty("minFilter", slot.sampler().minFilter());
        sampler.addProperty("wrapS", slot.sampler().wrapS());
        sampler.addProperty("wrapT", slot.sampler().wrapT());
        JsonObject texture = new JsonObject();
        texture.addProperty("sampler", file.addShared("samplers", sampler));
        texture.addProperty("source", file.addImage(slot.texture()));
        JsonObject info = new JsonObject();
        info.addProperty("index", file.addShared("textures", texture));
        info.addProperty("texCoord", slot.texCoord());
        UvTransform uv = slot.uvTransform();
        if (!uv.equals(UvTransform.IDENTITY)) {
            JsonObject transform = new JsonObject();
            transform.add("offset", pair(uv.offsetU(), uv.offsetV()));
            transform.addProperty("rotation", (float) Math.toRadians(uv.rotationDegrees()));
            transform.add("scale", pair(uv.tilingU(), uv.tilingV()));
            file.extend(info, "KHR_texture_transform", transform);
        }
        owner.add(name, info);
    }

    private static JsonArray pair(float a, float b) {
        JsonArray array = new JsonArray();
        array.add(a);
        array.add(b);
        return array;
    }
}
