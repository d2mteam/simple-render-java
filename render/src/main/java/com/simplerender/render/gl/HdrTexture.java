package com.simplerender.render.gl;

import com.simplerender.asset.HdrImage;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

/** A 360° image with HDR colours on the GPU, with mipmaps. */
public final class HdrTexture implements AutoCloseable {
    /** Larger values would become infinite in the texture's 16 bit floats. */
    private static final float MAX_VALUE = 65000.0f;

    private final int texture;

    public HdrTexture(HdrImage image) {
        int width = image.width();
        texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGB16F, width, image.height(), 0, GL11.GL_RGB,
                GL11.GL_FLOAT, (ByteBuffer) null);
        float[] row = new float[width * 3];
        for (int y = 0; y < image.height(); y++) {
            for (int i = 0; i < row.length; i++) {
                row[i] = Math.min(image.rgb()[y * row.length + i], MAX_VALUE);
            }
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, y, width, 1, GL11.GL_RGB, GL11.GL_FLOAT, row);
        }
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
    }

    public void bind(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
    }

    @Override
    public void close() {
        GL11.glDeleteTextures(texture);
    }
}
