package com.simplerender.asset;

/** The texture slots of a {@link MaterialData}: what each image controls. */
public enum TextureMap {
    /** Multiplies the base colour (RGB). */
    BASE_COLOR(TextureColorSpace.SRGB),
    /** Multiplies the metallic value (one channel). */
    METALLIC(TextureColorSpace.LINEAR),
    /** Multiplies the roughness value (one channel). */
    ROUGHNESS(TextureColorSpace.LINEAR),
    /** Tangent-space normal, OpenGL convention (green points up). */
    NORMAL(TextureColorSpace.LINEAR),
    /** Ambient occlusion: darkens indirect light only (one channel). */
    OCCLUSION(TextureColorSpace.LINEAR),
    /** Multiplies the emissive colour (RGB). */
    EMISSIVE(TextureColorSpace.SRGB),
    /** Multiplies the opacity (one channel). */
    ALPHA(TextureColorSpace.LINEAR);

    private final TextureColorSpace colorSpace;

    TextureMap(TextureColorSpace colorSpace) {
        this.colorSpace = colorSpace;
    }

    /** How image files for this slot are normally encoded. */
    public TextureColorSpace colorSpace() {
        return colorSpace;
    }
}
