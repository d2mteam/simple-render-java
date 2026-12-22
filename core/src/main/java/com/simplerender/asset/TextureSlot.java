package com.simplerender.asset;

/**
 * A texture as used by one {@link TextureMap} of a material: the image plus how to read it.
 *
 * @param texCoord  UV set of the mesh, 0 or 1
 * @param channel   which channel single-value maps (metallic, roughness, occlusion, alpha) read;
 *                  ignored by colour and normal maps
 * @param generator the settings {@code texture} was generated from, or {@code null} if it came
 *                  from an image file. The editor uses it to show the settings again.
 */
public record TextureSlot(
        TextureData texture,
        SamplerData sampler,
        int texCoord,
        UvTransform uvTransform,
        Channel channel,
        ProceduralTexture generator) {

    public enum Channel {
        RED,
        GREEN,
        BLUE,
        ALPHA
    }

    public TextureSlot {
        if (texture == null) {
            throw new IllegalArgumentException("Texture data is required");
        }
        sampler = sampler == null ? SamplerData.defaults() : sampler;
        texCoord = Math.clamp(texCoord, 0, 1);
        uvTransform = uvTransform == null ? UvTransform.IDENTITY : uvTransform;
        channel = channel == null ? Channel.RED : channel;
    }

    /** An image with default sampling, UV set 0 and no UV transform. */
    public static TextureSlot of(TextureData texture) {
        return new TextureSlot(texture, null, 0, null, null, null);
    }

    /** Generates {@code settings} for use as {@code map}; as a normal map, the pattern becomes bumps. */
    public static TextureSlot generated(ProceduralTexture settings, TextureMap map) {
        TextureData texture = map == TextureMap.NORMAL
                ? settings.generateNormalMap()
                : settings.generate(map.colorSpace());
        return new TextureSlot(texture, null, 0, null, null, settings);
    }

    public TextureSlot withSampler(SamplerData sampler) {
        return new TextureSlot(texture, sampler, texCoord, uvTransform, channel, generator);
    }

    public TextureSlot withTexCoord(int texCoord) {
        return new TextureSlot(texture, sampler, texCoord, uvTransform, channel, generator);
    }

    public TextureSlot withUvTransform(UvTransform uvTransform) {
        return new TextureSlot(texture, sampler, texCoord, uvTransform, channel, generator);
    }

    public TextureSlot withChannel(Channel channel) {
        return new TextureSlot(texture, sampler, texCoord, uvTransform, channel, generator);
    }
}
