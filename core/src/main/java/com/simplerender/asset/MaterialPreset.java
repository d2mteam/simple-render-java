package com.simplerender.asset;

import com.simplerender.asset.ProceduralTexture.Kind;
import com.simplerender.math.Vector3f;
import java.util.function.Consumer;

/** Ready-made materials to start from; every value can be changed afterwards. */
public enum MaterialPreset {
    GLOSSY_PLASTIC(Group.PLASTIC),
    MATTE_PLASTIC(Group.PLASTIC),
    RUBBER(Group.PLASTIC),

    GOLD(Group.METAL),
    SILVER(Group.METAL),
    COPPER(Group.METAL),
    BRASS(Group.METAL),
    ALUMINIUM(Group.METAL),
    IRON(Group.METAL),
    CHROME(Group.METAL),
    BRUSHED_STEEL(Group.METAL),

    COTTON(Group.FABRIC),
    LINEN(Group.FABRIC),
    DENIM(Group.FABRIC),
    WOOL(Group.FABRIC),
    VELVET(Group.FABRIC),
    SILK(Group.FABRIC),
    LEATHER(Group.FABRIC),

    CERAMIC(Group.OTHER),
    CAR_PAINT(Group.OTHER),
    LACQUERED_WOOD(Group.OTHER),
    GLASS(Group.OTHER),
    FROSTED_GLASS(Group.OTHER),
    WATER(Group.OTHER),
    DIAMOND(Group.OTHER),
    WAX(Group.OTHER);

    /** Groups for a menu. */
    public enum Group {
        PLASTIC,
        METAL,
        FABRIC,
        OTHER
    }

    private final Group group;

    MaterialPreset(Group group) {
        this.group = group;
    }

    public Group group() {
        return group;
    }

    /** Makes the material. Takes a moment for those with textures, which are generated each time. */
    public MaterialData material() {
        return switch (this) {
            case GLOSSY_PLASTIC -> surface(0.60f, 0.03f, 0.02f, 0.2f);
            case MATTE_PLASTIC -> surface(0.03f, 0.18f, 0.45f, 0.55f);
            case RUBBER -> surface(0.025f, 0.025f, 0.025f, 0.85f);

            case GOLD -> metal(1.00f, 0.71f, 0.29f, 0.2f);
            case SILVER -> metal(0.95f, 0.93f, 0.88f, 0.15f);
            case COPPER -> metal(0.95f, 0.64f, 0.54f, 0.25f);
            case BRASS -> metal(0.91f, 0.78f, 0.42f, 0.3f);
            case ALUMINIUM -> metal(0.91f, 0.92f, 0.92f, 0.4f);
            case IRON -> metal(0.56f, 0.57f, 0.58f, 0.55f);
            case CHROME -> metal(0.55f, 0.556f, 0.554f, 0.03f);
            // Brushed along U, so the highlights are long across it.
            case BRUSHED_STEEL -> metal(0.62f, 0.61f, 0.60f, 0.35f).with(m -> {
                m.anisotropic = 0.85f;
                m.anisotropicRotation = 90.0f;
            });

            case COTTON -> cloth(0.42f, 0.50f, 0.56f, 0.15f, 0.6f)
                    .with(textures(pattern(Kind.WEAVE, 28, 1, 0.7f), 4, 4, true, 2.5f));
            case LINEN -> cloth(0.42f, 0.33f, 0.21f, 0.2f, 0.6f)
                    .with(textures(pattern(Kind.WEAVE, 20, 1, 0.55f), 4, 4, true, 3.0f));
            case DENIM -> cloth(1.0f, 1.0f, 1.0f, 0.15f, 0.5f)
                    .with(textures(pattern(Kind.WEAVE, 32, 3, 1.0f).with(d -> {
                        d.colorA = new Vector3f(0.025f, 0.055f, 0.14f);
                        d.colorB = new Vector3f(0.33f, 0.37f, 0.43f);
                    }), 4, 4, true, 2.5f));
            case WOOL -> cloth(0.07f, 0.15f, 0.11f, 0.5f, 0.7f)
                    .with(m -> m.sheenColor = new Vector3f(0.35f, 0.55f, 0.45f))
                    .with(textures(pattern(Kind.NOISE, 32, 3, 0.3f), 3, 3, true, 3.0f));
            case VELVET -> cloth(0.10f, 0.004f, 0.01f, 1.0f, 0.35f).with(m -> {
                m.sheenColor = new Vector3f(0.9f, 0.12f, 0.15f);
                m.specular = 0.0f;
            });
            case SILK -> surface(0.35f, 0.02f, 0.12f, 0.38f).with(m -> {
                m.specular = 0.8f;
                m.specularTint = 0.7f;
                m.anisotropic = 0.7f;
                m.sheen = 0.3f;
                m.sheenColor = new Vector3f(1.0f, 0.45f, 0.65f);
                m.sheenRoughness = 0.4f;
            });
            case LEATHER -> surface(0.13f, 0.045f, 0.018f, 0.45f)
                    .with(textures(pattern(Kind.VORONOI, 28, 1, 0.0f).with(d -> d.gap = 0.35f), 4, 4, false, 1.0f));

            case CERAMIC -> surface(0.80f, 0.78f, 0.73f, 0.6f).with(m -> m.clearcoat = 1.0f);
            case CAR_PAINT -> surface(0.50f, 0.01f, 0.015f, 0.45f).with(m -> {
                m.metallic = 0.5f;
                m.clearcoat = 1.0f;
            });
            case LACQUERED_WOOD -> surface(1.0f, 1.0f, 1.0f, 0.55f).with(m -> {
                m.clearcoat = 0.8f;
                m.clearcoatRoughness = 0.08f;
            }).with(textures(pattern(Kind.NOISE, 4, 6, 1.0f).with(d -> {
                d.colorA = new Vector3f(0.13f, 0.048f, 0.018f);
                d.colorB = new Vector3f(0.30f, 0.135f, 0.055f);
            }), 1, 6, true, 0.0f)); // stretched into grain
            case GLASS -> clear(0.96f, 0.98f, 0.97f, 0.0f, 1.5f);
            case FROSTED_GLASS -> clear(0.96f, 0.98f, 0.97f, 0.35f, 1.5f);
            case WATER -> clear(0.85f, 0.95f, 0.97f, 0.0f, 1.333f);
            case DIAMOND -> clear(0.98f, 0.98f, 0.98f, 0.0f, 2.42f);
            case WAX -> surface(0.80f, 0.52f, 0.22f, 0.45f).with(m -> m.subsurface = 1.0f);
        };
    }

    private static MaterialData surface(float red, float green, float blue, float roughness) {
        return MaterialData.DEFAULT.with(m -> {
            m.baseColor = new Vector3f(red, green, blue);
            m.roughness = roughness;
        });
    }

    /** Something that light goes through, tinted by its colour. */
    private static MaterialData clear(float red, float green, float blue, float roughness, float ior) {
        return surface(red, green, blue, roughness).with(m -> {
            m.transmission = 1.0f;
            m.ior = ior;
        });
    }

    private static MaterialData metal(float red, float green, float blue, float roughness) {
        return surface(red, green, blue, roughness).with(m -> m.metallic = 1.0f);
    }

    private static MaterialData cloth(float red, float green, float blue, float sheen, float sheenRoughness) {
        return surface(red, green, blue, 0.95f).with(m -> {
            m.specular = 0.2f;
            m.sheen = sheen;
            m.sheenRoughness = sheenRoughness;
        });
    }

    /** A pattern in greys, so that the base colour of the material still decides its colour. */
    private static ProceduralTexture pattern(Kind kind, int scale, int detail, float darker) {
        return ProceduralTexture.defaults(kind).with(d -> {
            d.colorA = Vector3f.ONE;
            d.colorB = new Vector3f(darker, darker, darker);
            d.scale = scale;
            d.detail = detail;
        });
    }

    /** Puts a pattern on the surface as colour (if wanted) and as bumps (if {@code normalStrength} is not 0). */
    private static Consumer<MaterialData.Draft> textures(ProceduralTexture pattern, float tilingU, float tilingV,
            boolean colored, float normalStrength) {
        UvTransform transform = new UvTransform(0.0f, 0.0f, tilingU, tilingV, 0.0f);
        return m -> {
            if (colored) {
                m.textures.put(TextureMap.BASE_COLOR,
                        TextureSlot.generated(pattern, TextureMap.BASE_COLOR).withUvTransform(transform));
            }
            if (normalStrength > 0.0f) {
                m.normalStrength = normalStrength;
                m.textures.put(TextureMap.NORMAL,
                        TextureSlot.generated(pattern, TextureMap.NORMAL).withUvTransform(transform));
            }
        };
    }
}
