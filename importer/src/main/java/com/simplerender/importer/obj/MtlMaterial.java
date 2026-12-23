package com.simplerender.importer.obj;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.UvTransform;
import com.simplerender.math.Vector3f;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/** What one {@code newmtl} block says, and how that becomes a PBR material. */
final class MtlMaterial {
    float[] kd;
    float[] ks;
    float[] ke;
    Float ns;
    Float opacity;
    Float pr;
    Float pm;
    float ps;
    float pc;
    Float pcr;
    float aniso;
    float anisor; // in turns
    final Map<TextureMap, MtlMap> maps = new EnumMap<>(TextureMap.class);

    /**
     * The old shininess {@code Ns} (0 to 1000) becomes roughness like in Blender's importer:
     * 1000 is a mirror, 0 is rough. A material without any specular colour is matte. {@code Pr} and
     * {@code Pm} are the PBR values and win over this; the others are sheen, clearcoat and anisotropic.
     */
    MaterialData toMaterialData(Path mtlFile, ObjTextures textures) {
        boolean cutout = maps.containsKey(TextureMap.ALPHA);
        MtlMap alphaMap = maps.get(TextureMap.ALPHA);
        MtlMap colorMap = maps.get(TextureMap.BASE_COLOR);
        // The same image for colour and opacity (a PNG with an alpha channel): the colour map already has it.
        boolean alphaInColorMap = alphaMap != null && colorMap != null && alphaMap.file().equals(colorMap.file());

        MaterialData result = MaterialData.DEFAULT.with(m -> {
            if (kd != null) {
                m.baseColor = vector(kd);
            }
            m.metallic = pm == null ? 0.0f : clamp(pm);
            if (pr != null) {
                m.roughness = clamp(pr);
            } else if (ks != null && ks[0] + ks[1] + ks[2] == 0.0f) {
                m.roughness = 1.0f;
            } else if (ns != null) {
                m.roughness = 1.0f - (float) Math.sqrt(clamp(ns / 1000.0f));
            }
            m.sheen = clamp(ps);
            m.clearcoat = clamp(pc);
            if (pcr != null) {
                m.clearcoatRoughness = clamp(pcr);
            }
            m.anisotropic = clamp(aniso);
            m.anisotropicRotation = anisor * 360.0f;
            boolean glows = ke != null && ke[0] + ke[1] + ke[2] > 0.0f;
            if (glows) {
                m.emissiveColor = vector(ke);
                m.emissiveStrength = 1.0f;
            } else if (maps.containsKey(TextureMap.EMISSIVE)) {
                m.emissiveStrength = 1.0f; // the colour of the glow is in the image
            }
            m.opacity = opacity == null ? 1.0f : clamp(opacity);
            if (cutout) {
                m.alphaMode = m.opacity < 1.0f ? AlphaMode.BLEND : AlphaMode.MASK;
            } else if (m.opacity < 1.0f) {
                m.alphaMode = AlphaMode.BLEND;
            }
            MtlMap normalMap = maps.get(TextureMap.NORMAL);
            if (normalMap != null) {
                m.normalStrength = normalMap.bumpStrength();
            }
        });
        for (Map.Entry<TextureMap, MtlMap> entry : maps.entrySet()) {
            if (entry.getKey() == TextureMap.ALPHA && alphaInColorMap) {
                continue;
            }
            TextureSlot slot = slot(entry.getKey(), entry.getValue(), mtlFile, textures);
            if (slot != null) {
                result = result.withTexture(entry.getKey(), slot);
            }
        }
        return result;
    }

    private static TextureSlot slot(TextureMap map, MtlMap options, Path mtlFile, ObjTextures textures) {
        TextureData texture = textures.load(options.file(), mtlFile, map.colorSpace());
        if (texture == null) {
            return null;
        }
        // OBJ counts V upwards and the mesh was flipped to count it downwards, so the offset flips too.
        UvTransform transform = new UvTransform(options.offsetU(), 1.0f - options.scaleV() - options.offsetV(),
                options.scaleU(), options.scaleV(), 0.0f);
        SamplerData sampler = options.clamp()
                ? new SamplerData(SamplerData.LINEAR_MIPMAP_LINEAR, SamplerData.LINEAR, SamplerData.CLAMP_TO_EDGE,
                        SamplerData.CLAMP_TO_EDGE)
                : null;
        return new TextureSlot(texture, sampler, 0, transform, options.channel(), null);
    }

    private static Vector3f vector(float[] rgb) {
        return new Vector3f(rgb[0], rgb[1], rgb[2]);
    }

    private static float clamp(float value) {
        return Math.clamp(value, 0.0f, 1.0f);
    }
}
