package com.simplerender.render;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.render.gl.GpuSampler;
import com.simplerender.render.gl.ShaderProgram;

/**
 * Hands a material to a shader that includes {@code material.glsl}: sets its uniforms and
 * binds its textures.
 *
 * <p>Materials use texture units 0 to {@value #TEXTURE_UNITS} - 1, in the order of
 * {@link TextureMap}. Other textures of the same shader must use higher units.
 */
final class MaterialBinder {
    static final int TEXTURE_UNITS = 7;

    // Uniform names are built once: joining strings for every draw call would only make garbage.
    private static final String[] MAP = names("uMap");
    private static final String[] USED = names("uMapUsed");
    private static final String[] UV_SET = names("uMapUvSet");
    private static final String[] UV_ROW_U = names("uMapUvRowU");
    private static final String[] UV_ROW_V = names("uMapUvRowV");
    private static final String[] CHANNEL = names("uMapChannel");

    private final GpuResourceCache resources;

    MaterialBinder(GpuResourceCache resources) {
        this.resources = resources;
    }

    /** Whether the material can be drawn with {@code SIMPLE_MATERIAL} defined, see {@code material.glsl}. */
    static boolean isSimple(MaterialData material) {
        return material.subsurface() == 0.0f && material.anisotropic() == 0.0f && material.sheen() == 0.0f
                && material.clearcoat() == 0.0f && material.transmission() == 0.0f;
    }

    /** Whether light passes through a plain material, so that it shows what is behind it. */
    static boolean isTransmissive(MaterialData material) {
        boolean metal = material.metallic() >= 1.0f && material.texture(TextureMap.METALLIC).isEmpty();
        return material.transmission() > 0.0f && !metal;
    }

    /** Call once after compiling a shader: tells it which texture unit each map is on. */
    static void assignTextureUnits(ShaderProgram shader) {
        shader.use();
        for (int unit = 0; unit < TEXTURE_UNITS; unit++) {
            shader.setInt(MAP[unit], unit);
        }
    }

    /** Sets everything {@code material.glsl} needs. {@code shader} must be in use. */
    void bind(ShaderProgram shader, MaterialData material) {
        shader.setVec3("uBaseColor", material.baseColor());
        shader.setFloat("uOpacity", material.opacity());
        shader.setFloat("uMetallic", material.metallic());
        shader.setFloat("uRoughness", material.roughness());
        shader.setFloat("uSpecular", material.specular());
        shader.setFloat("uSpecularTint", material.specularTint());
        shader.setFloat("uSubsurface", material.subsurface());
        shader.setFloat("uAnisotropic", material.anisotropic());
        shader.setFloat("uAnisotropicRotation", material.anisotropicRotation());
        shader.setVec3("uSheen", material.sheenColor().scale(material.sheen()));
        shader.setFloat("uSheenRoughness", material.sheenRoughness());
        shader.setFloat("uClearcoat", material.clearcoat());
        shader.setFloat("uClearcoatRoughness", material.clearcoatRoughness());
        shader.setFloat("uTransmission", material.transmission());
        shader.setFloat("uIor", material.ior());
        shader.setVec3("uEmission", material.emissiveColor().scale(material.emissiveStrength()));
        shader.setFloat("uNormalStrength", material.normalStrength());
        shader.setFloat("uOcclusionStrength", material.occlusionStrength());
        shader.setInt("uAlphaMode", material.alphaMode().ordinal());
        shader.setFloat("uAlphaCutoff", material.alphaCutoff());

        for (TextureMap map : TextureMap.values()) {
            int unit = map.ordinal();
            TextureSlot slot = material.texture(map).orElse(null);
            shader.setInt(USED[unit], slot == null ? 0 : 1);
            if (slot == null) {
                continue;
            }
            resources.texture(slot.texture()).bind(unit);
            resources.sampler(slot.sampler()).bind(unit);
            float[] rows = slot.uvTransform().rows();
            shader.setInt(UV_SET[unit], slot.texCoord());
            shader.setVec3(UV_ROW_U[unit], rows[0], rows[1], rows[2]);
            shader.setVec3(UV_ROW_V[unit], rows[3], rows[4], rows[5]);
            int channel = slot.channel().ordinal();
            shader.setVec4(CHANNEL[unit],
                    channel == 0 ? 1 : 0, channel == 1 ? 1 : 0, channel == 2 ? 1 : 0, channel == 3 ? 1 : 0);
        }
    }

    private static String[] names(String array) {
        String[] names = new String[TEXTURE_UNITS];
        for (int unit = 0; unit < TEXTURE_UNITS; unit++) {
            names[unit] = array + "[" + unit + "]";
        }
        return names;
    }

    /**
     * Removes the sampler objects. Call at the end of every pass that used {@link #bind}:
     * a sampler left behind would override the filtering of the next pass's textures.
     */
    static void unbind() {
        for (int unit = 0; unit < TEXTURE_UNITS; unit++) {
            GpuSampler.unbind(unit);
        }
    }
}
