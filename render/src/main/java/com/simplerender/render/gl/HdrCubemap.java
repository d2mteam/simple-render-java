package com.simplerender.render.gl;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

/**
 * An image of everything around one point, on the six faces of a cube, with HDR colours. Each
 * face and mipmap level can be rendered into.
 */
public final class HdrCubemap implements AutoCloseable {
    private final int size;
    private final int texture;
    private final int framebuffer;

    public HdrCubemap(int size, int levels) {
        this.size = size;
        texture = GL11.glGenTextures();
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, texture);
        for (int level = 0; level < levels; level++) {
            for (int face = 0; face < 6; face++) {
                GL11.glTexImage2D(GL13.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, level, GL30.GL_RGBA16F,
                        size >> level, size >> level, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (ByteBuffer) null);
            }
        }
        parameter(GL12.GL_TEXTURE_MAX_LEVEL, levels - 1);
        parameter(GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        parameter(GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        parameter(GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        parameter(GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        parameter(GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
        GL11.glEnable(GL32.GL_TEXTURE_CUBE_MAP_SEAMLESS); // blend across the edges of the cube
        framebuffer = GL30.glGenFramebuffers();
    }

    /** Makes one face the target of draw calls. Faces are in OpenGL's order: +X, -X, +Y, -Y, +Z, -Z. */
    public void bindFace(int face, int level) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL13.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, texture, level);
        GL11.glViewport(0, 0, size >> level, size >> level);
    }

    public void bind(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, texture);
    }

    /** Fills all smaller levels from the largest one. */
    public void generateMipmaps() {
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, texture);
        GL30.glGenerateMipmap(GL13.GL_TEXTURE_CUBE_MAP);
    }

    @Override
    public void close() {
        GL30.glDeleteFramebuffers(framebuffer);
        GL11.glDeleteTextures(texture);
    }

    private static void parameter(int name, int value) {
        GL11.glTexParameteri(GL13.GL_TEXTURE_CUBE_MAP, name, value);
    }
}
