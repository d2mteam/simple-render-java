package com.simplerender.render.gl;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * A stack of square depth images in one texture, to render shadow maps into. However many there
 * are, a shader needs only one texture unit to read them all.
 */
public final class DepthTextureArray implements AutoCloseable {
    private final int size;
    private final int layers;
    private final int texture;
    private final int framebuffer;
    private final int plainSampler;

    public DepthTextureArray(int size, int layers) {
        this.size = size;
        this.layers = layers;
        texture = GL11.glGenTextures();
        GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, texture);
        GL12.glTexImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, GL14.GL_DEPTH_COMPONENT24, size, size, layers, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
        // With a depth to compare to, the GPU returns how many of the four nearest texels are farther away.
        parameter(GL14.GL_TEXTURE_COMPARE_MODE, GL30.GL_COMPARE_REF_TO_TEXTURE);
        parameter(GL14.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
        parameter(GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        parameter(GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        // Outside of the image there is nothing in the way.
        parameter(GL11.GL_TEXTURE_WRAP_S, GL13.GL_CLAMP_TO_BORDER);
        parameter(GL11.GL_TEXTURE_WRAP_T, GL13.GL_CLAMP_TO_BORDER);
        GL11.glTexParameterfv(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_BORDER_COLOR, new float[] { 1, 1, 1, 1 });

        plainSampler = GL33.glGenSamplers();
        GL33.glSamplerParameteri(plainSampler, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        GL33.glSamplerParameteri(plainSampler, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL33.glSamplerParameteri(plainSampler, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL33.glSamplerParameteri(plainSampler, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL33.glSamplerParameteri(plainSampler, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

        framebuffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
    }

    public int layers() {
        return layers;
    }

    /** Clears one layer and makes its lower left {@code resolution} x {@code resolution} pixels the render target. */
    public void beginLayer(int layer, int resolution) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTextureLayer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, texture, 0, layer);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glViewport(0, 0, resolution, resolution);
    }

    /** For a {@code sampler2DArrayShadow}: reading gives the share of nearby texels that is not in front. */
    public void bindForComparison(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, texture);
    }

    /** For a {@code sampler2DArray}: reading gives the stored depth. Undo with {@link GpuSampler#unbind}. */
    public void bindPlain(int unit) {
        bindForComparison(unit);
        GL33.glBindSampler(unit, plainSampler);
    }

    @Override
    public void close() {
        GL30.glDeleteFramebuffers(framebuffer);
        GL33.glDeleteSamplers(plainSampler);
        GL11.glDeleteTextures(texture);
    }

    private static void parameter(int name, int value) {
        GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, name, value);
    }
}
