package com.simplerender.render.gl;

import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * A 2D RGBA texture with mipmaps.
 *
 * <p>sRGB textures (colour data such as base colour) are stored as {@code GL_SRGB8_ALPHA8}
 * so the GPU converts them to linear values when sampling; everything else is plain RGBA8.
 */
public final class GpuTexture implements AutoCloseable {
    /**
     * Uploads happen on a texture unit that no shader uses: on any other unit they would replace
     * a texture that is bound there for the next draw call.
     */
    private static final int UPLOAD_UNIT = 31;

    private final int textureId;
    private final long bytes;

    public GpuTexture(TextureData texture) {
        textureId = GL11.glGenTextures();
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + UPLOAD_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);

        int internalFormat = texture.colorSpace() == TextureColorSpace.SRGB ? GL21.GL_SRGB8_ALPHA8 : GL11.GL_RGBA8;
        int size = texture.width() * texture.height() * 4;
        bytes = size * 4L / 3; // the mipmaps add a third
        ByteBuffer pixels = MemoryUtil.memAlloc(size); // freed right away, unlike a garbage-collected buffer
        try {
            texture.writeTo(pixels);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, texture.width(), texture.height(), 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels.flip());
        } finally {
            MemoryUtil.memFree(pixels);
        }
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
    }

    /** GPU memory used, including the mipmaps. */
    public long bytes() {
        return bytes;
    }

    public void bind(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
    }

    @Override
    public void close() {
        GL11.glDeleteTextures(textureId);
    }
}
