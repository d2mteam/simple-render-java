package com.simplerender.render.nodes;

import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureData;
import java.util.List;

/**
 * A node graph turned into a shader.
 *
 * @param source    GLSL that stands in for {@code material.glsl}. It holds the structure of the graph only,
 *                  so two graphs that differ in numbers alone have equal sources and share one program
 * @param constants the numbers of the graph, to set as the vec4 array {@value ConstantPool#UNIFORM}
 * @param images    the images the shader samples: image {@code i} is {@code uImage<i>} on {@link #textureUnit}
 * @param transmissive whether a BSDF that lets light through feeds the output; the source then defines
 *                     {@code TRANSMISSION}
 */
public record GeneratedMaterial(String source, float[] constants, List<ImageBinding> images, boolean transmissive) {
    /** Graph images use units 0 to 6 and 11 to 30; 7 to 10 are for shadows and the environment, 31 for uploads. */
    public static final int MAX_IMAGES = 27;
    private static final int FIRST_HIGH_UNIT = 11;
    private static final int LOW_UNITS = 7;

    /** An image and how it is read. */
    public record ImageBinding(TextureData texture, SamplerData sampler) {
    }

    public static int textureUnit(int image) {
        return image < LOW_UNITS ? image : image - LOW_UNITS + FIRST_HIGH_UNIT;
    }
}
