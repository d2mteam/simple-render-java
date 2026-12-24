package com.simplerender.render.gl;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;

/** A long list of vectors that shaders read with {@code texelFetch} from a {@code samplerBuffer}, in any order. */
public final class BufferTexture implements AutoCloseable {
    private final int buffer = GL15.glGenBuffers();
    private final int texture = GL11.glGenTextures();

    /** @param vectors four numbers for each */
    public void load(float[] vectors) {
        GL15.glBindBuffer(GL31.GL_TEXTURE_BUFFER, buffer);
        GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, vectors, GL15.GL_DYNAMIC_DRAW);
    }

    public void bind(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, texture);
        GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, buffer);
    }

    @Override
    public void close() {
        GL11.glDeleteTextures(texture);
        GL15.glDeleteBuffers(buffer);
    }
}
