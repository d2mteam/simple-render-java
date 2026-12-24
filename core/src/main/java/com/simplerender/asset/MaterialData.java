package com.simplerender.asset;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.math.Vector3f;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The material of a surface: the values of Disney's principled BRDF (Burley 2012), its textures, and how
 * it glows and lets light through. Immutable; {@link #with} makes a changed copy. {@link MaterialPreset}
 * has ready-made ones.
 *
 * <p>Each value is multiplied by the matching texture, if there is one, so a value of 1 (or
 * white) shows the texture unchanged. Colours are linear.
 *
 * @param opacity             1 = solid, 0 = invisible; only used by {@link AlphaMode#MASK} and
 *                            {@link AlphaMode#BLEND}
 * @param metallic            0 = plastic, wood, stone...; 1 = bare metal
 * @param roughness           0 = mirror, 1 = matt
 * @param specular            how much a non-metal reflects seen from straight above: 0 = nothing, 0.5 = as much as
 *                            its {@code ior} says (4 % for 1.5, as plastic and most other things), 1 = twice that
 * @param specularTint        non-metals: 0 = white reflections, 1 = in the hue of the base colour, like silk
 * @param subsurface          0 = hard, 1 = light spreads under the surface and softens the shading: wax, skin
 * @param anisotropic         0 = round highlights, 1 = long ones, as on brushed metal and satin
 * @param anisotropicRotation the way the highlights are long, in degrees counter-clockwise from the right side
 *                            of the image; brushing runs across it
 * @param sheen               0 to 1: glow of the fine fibres of cloth where the surface turns away
 * @param sheenRoughness      0.1 = only a thin edge glows, 1 = nearly all of the surface
 * @param clearcoat           0 to 1: a clear layer on top, like lacquer; the normal map does not bend it
 * @param clearcoatRoughness  0 = mirror, 1 = matt, for the clear layer
 * @param transmission        0 = light that enters a non-metal is scattered back out, 1 = it passes through and is
 *                            bent, as in glass and water; the base colour then tints it
 * @param ior                 index of refraction of a non-metal, for how much light is reflected and bent: 1 = not at
 *                            all, 1.33 = water, 1.5 = glass and plastic, 2.42 = diamond
 * @param emissiveStrength    brightness of the light the surface gives off itself
 * @param normalStrength      how strongly the normal map bends the surface, 1 = as authored
 * @param occlusionStrength   0 = ignore the occlusion map, 1 = full effect
 * @param alphaCutoff         {@link AlphaMode#MASK}: parts with less opacity than this are cut out
 * @param doubleSided         also show the back of the triangles
 * @param nodes               the material's node graph, or {@code null} to use the values and textures above.
 *                            With a graph the renderer draws what the graph's Material Output gets and ignores
 *                            everything above except alphaMode, alphaCutoff and doubleSided, which still apply.
 *                            The values stay, so switching nodes off brings the plain material back.
 */
public record MaterialData(
        Vector3f baseColor,
        float opacity,
        float metallic,
        float roughness,
        float specular,
        float specularTint,
        float subsurface,
        float anisotropic,
        float anisotropicRotation,
        float sheen,
        Vector3f sheenColor,
        float sheenRoughness,
        float clearcoat,
        float clearcoatRoughness,
        float transmission,
        float ior,
        Vector3f emissiveColor,
        float emissiveStrength,
        float normalStrength,
        float occlusionStrength,
        AlphaMode alphaMode,
        float alphaCutoff,
        boolean doubleSided,
        Map<TextureMap, TextureSlot> textures,
        NodeGraph nodes) {

    /** Plain light grey, half rough, not metallic, no textures. */
    public static final MaterialData DEFAULT = new MaterialData(
            new Vector3f(0.8f, 0.8f, 0.8f), 1.0f, 0.0f, 0.5f, 0.5f, 0.0f, 0.0f, 0.0f, 0.0f,
            0.0f, Vector3f.ONE, 0.5f, 0.0f, 0.03f, 0.0f, 1.5f, Vector3f.ONE, 0.0f, 1.0f, 1.0f,
            AlphaMode.OPAQUE, 0.5f, true, Map.of(), null);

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
        return new MaterialData(draft.baseColor, draft.opacity, draft.metallic, draft.roughness, draft.specular,
                draft.specularTint, draft.subsurface, draft.anisotropic, draft.anisotropicRotation, draft.sheen,
                draft.sheenColor, draft.sheenRoughness, draft.clearcoat, draft.clearcoatRoughness,
                draft.transmission, draft.ior, draft.emissiveColor, draft.emissiveStrength, draft.normalStrength,
                draft.occlusionStrength, draft.alphaMode, draft.alphaCutoff, draft.doubleSided, draft.textures,
                draft.nodes);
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
        public float specular;
        public float specularTint;
        public float subsurface;
        public float anisotropic;
        public float anisotropicRotation;
        public float sheen;
        public Vector3f sheenColor;
        public float sheenRoughness;
        public float clearcoat;
        public float clearcoatRoughness;
        public float transmission;
        public float ior;
        public Vector3f emissiveColor;
        public float emissiveStrength;
        public float normalStrength;
        public float occlusionStrength;
        public AlphaMode alphaMode;
        public float alphaCutoff;
        public boolean doubleSided;
        public final Map<TextureMap, TextureSlot> textures = new EnumMap<>(TextureMap.class);
        public NodeGraph nodes;

        private Draft(MaterialData m) {
            baseColor = m.baseColor;
            opacity = m.opacity;
            metallic = m.metallic;
            roughness = m.roughness;
            specular = m.specular;
            specularTint = m.specularTint;
            subsurface = m.subsurface;
            anisotropic = m.anisotropic;
            anisotropicRotation = m.anisotropicRotation;
            sheen = m.sheen;
            sheenColor = m.sheenColor;
            sheenRoughness = m.sheenRoughness;
            clearcoat = m.clearcoat;
            clearcoatRoughness = m.clearcoatRoughness;
            transmission = m.transmission;
            ior = m.ior;
            emissiveColor = m.emissiveColor;
            emissiveStrength = m.emissiveStrength;
            normalStrength = m.normalStrength;
            occlusionStrength = m.occlusionStrength;
            alphaMode = m.alphaMode;
            alphaCutoff = m.alphaCutoff;
            doubleSided = m.doubleSided;
            textures.putAll(m.textures);
            nodes = m.nodes;
        }
    }
}
