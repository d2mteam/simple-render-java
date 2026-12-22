package com.simplerender.asset;

import com.simplerender.math.Vector3f;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * A PBR (metallic-roughness) material. Immutable; {@link #with} makes a changed copy.
 *
 * <p>Each value is multiplied by the matching texture, if there is one, so a value of 1 (or
 * white) shows the texture unchanged. Colours are linear.
 *
 * @param opacity           1 = solid, 0 = invisible; only used by {@link AlphaMode#MASK} and
 *                          {@link AlphaMode#BLEND}
 * @param metallic          0 = plastic, wood, stone...; 1 = bare metal
 * @param roughness         0 = mirror, 1 = matt
 * @param emissiveStrength  brightness of the light the surface gives off itself
 * @param normalStrength    how strongly the normal map bends the surface, 1 = as authored
 * @param occlusionStrength 0 = ignore the occlusion map, 1 = full effect
 * @param alphaCutoff       {@link AlphaMode#MASK}: parts with less opacity than this are cut out
 * @param doubleSided       also show the back of the triangles
 */
public record MaterialData(
        Vector3f baseColor,
        float opacity,
        float metallic,
        float roughness,
        Vector3f emissiveColor,
        float emissiveStrength,
        float normalStrength,
        float occlusionStrength,
        AlphaMode alphaMode,
        float alphaCutoff,
        boolean doubleSided,
        Map<TextureMap, TextureSlot> textures) {

    /** Plain light grey, half rough, not metallic, no textures. */
    public static final MaterialData DEFAULT = new MaterialData(
            new Vector3f(0.8f, 0.8f, 0.8f), 1.0f, 0.0f, 0.5f, Vector3f.ONE, 0.0f, 1.0f, 1.0f,
            AlphaMode.OPAQUE, 0.5f, true, Map.of());

    /** How the material's opacity is used (same meaning as glTF {@code alphaMode}). */
    public enum AlphaMode {
        /** Opacity is ignored. */
        OPAQUE,
        /** Parts below the cutoff are not drawn at all. */
        MASK,
        /** Blended over whatever is behind. */
        BLEND;

        /** Parses a glTF alpha mode name; anything unknown is treated as {@link #OPAQUE}. */
        public static AlphaMode parse(String name) {
            if (name == null) {
                return OPAQUE;
            }
            try {
                return valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return OPAQUE;
            }
        }
    }

    public MaterialData {
        textures = Map.copyOf(textures);
    }

    public Optional<TextureSlot> texture(TextureMap map) {
        return Optional.ofNullable(textures.get(map));
    }

    /** Copy with some values changed: {@code material.with(d -> d.roughness = 0.2f)}. */
    public MaterialData with(Consumer<Draft> change) {
        Draft draft = new Draft(this);
        change.accept(draft);
        return new MaterialData(draft.baseColor, draft.opacity, draft.metallic, draft.roughness, draft.emissiveColor,
                draft.emissiveStrength, draft.normalStrength, draft.occlusionStrength, draft.alphaMode,
                draft.alphaCutoff, draft.doubleSided, draft.textures);
    }

    /** Copy with one texture replaced, or removed if {@code slot} is {@code null}. */
    public MaterialData withTexture(TextureMap map, TextureSlot slot) {
        return with(draft -> {
            if (slot == null) {
                draft.textures.remove(map);
            } else {
                draft.textures.put(map, slot);
            }
        });
    }

    /** Editable copy used by {@link #with}. */
    public static final class Draft {
        public Vector3f baseColor;
        public float opacity;
        public float metallic;
        public float roughness;
        public Vector3f emissiveColor;
        public float emissiveStrength;
        public float normalStrength;
        public float occlusionStrength;
        public AlphaMode alphaMode;
        public float alphaCutoff;
        public boolean doubleSided;
        public final Map<TextureMap, TextureSlot> textures = new EnumMap<>(TextureMap.class);

        private Draft(MaterialData m) {
            baseColor = m.baseColor;
            opacity = m.opacity;
            metallic = m.metallic;
            roughness = m.roughness;
            emissiveColor = m.emissiveColor;
            emissiveStrength = m.emissiveStrength;
            normalStrength = m.normalStrength;
            occlusionStrength = m.occlusionStrength;
            alphaMode = m.alphaMode;
            alphaCutoff = m.alphaCutoff;
            doubleSided = m.doubleSided;
            textures.putAll(m.textures);
        }
    }
}
