package com.simplerender.render.gl;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An off-screen image to render into (a framebuffer object): a colour texture and,
 * optionally, a depth texture. Both textures can be sampled by a later pass.
 */
public final class RenderTarget implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(RenderTarget.class);

    /** What a pixel of the colour image can hold. */
    public enum Format {
        /** 8 bits per channel, from 0 to 1. */
        RGBA8(GL11.GL_RGBA8),
        /** 10 bits per channel, from 0 to 1: more precise than any 8 bit image made from it. */
        RGB10(GL11.GL_RGB10_A2),
        /** 16 bit floats, not limited to 1. */
        HDR(GL30.GL_RGBA16F),
        /** Two 16 bit floats. */
        RG16F(GL30.GL_RG16F),
        /** {@link #HDR} with a depth image. */
        HDR_DEPTH(GL30.GL_RGBA16F, true, false),
        /** {@link #HDR_DEPTH} with mipmaps of the colour image, see {@link #generateMipmaps}. */
        HDR_DEPTH_MIPMAPS(GL30.GL_RGBA16F, true, true);

        private final int glFormat;
        private final boolean depth;
        private final boolean mipmaps;

        Format(int glFormat) {
            this(glFormat, false, false);
        }

        Format(int glFormat, boolean depth, boolean mipmaps) {
            this.glFormat = glFormat;
            this.depth = depth;
            this.mipmaps = mipmaps;
        }
    }

    private final int width;
    private final int height;
    private final Format format;
    private final int framebuffer;
    private final int framebufferWithoutDepth; // the same as framebuffer when the target has no depth
    private final int colorTexture;
    private final int depthTexture; // 0 when the target has no depth

    private RenderTarget(int width, int height, Format format) {
        boolean withDepth = format.depth;
        this.width = width;
        this.height = height;
        this.format = format;
        colorTexture = createTexture(format.glFormat, GL11.GL_RGBA, GL11.GL_FLOAT);
        depthTexture = withDepth
                ? createTexture(GL30.GL_DEPTH24_STENCIL8, GL30.GL_DEPTH_STENCIL, GL30.GL_UNSIGNED_INT_24_8) : 0;
        if (format.mipmaps) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, colorTexture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        }
        framebuffer = createFramebuffer(depthTexture);
        framebufferWithoutDepth = withDepth ? createFramebuffer(0) : framebuffer;
    }

    /** HDR colour (16 bit float, not limited to 0..1) + depth, for drawing 3D geometry. */
    public static RenderTarget hdrWithDepth(int width, int height) {
        return new RenderTarget(width, height, Format.HDR_DEPTH);
    }

    /** 8 bit colour only, for the finished image. */
    public static RenderTarget colorOnly(int width, int height) {
        return colorOnly(Format.RGBA8, width, height);
    }

    /** A colour image without depth. */
    public static RenderTarget colorOnly(Format format, int width, int height) {
        return new RenderTarget(width, height, format);
    }

    /** Makes this the target of draw calls and sets the viewport to cover it. */
    public void bind() {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glViewport(0, 0, width, height);
    }

    /**
     * Like {@link #bind}, but only for the colour image: nothing is tested against the depth image
     * or written to it, which leaves it free to be read by the shader that draws.
     */
    public void bindWithoutDepth() {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebufferWithoutDepth);
        GL11.glViewport(0, 0, width, height);
    }

    /** Copies the colour and depth images of a target of the same size, which also has both. */
    public void copyFrom(RenderTarget source) {
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.framebuffer);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
                GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
    }

    /** Makes the mipmaps from the colour image, which stays bound to the unit. */
    public void generateMipmaps(int unit) {
        bindColorTexture(unit);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
    }

    public void bindColorTexture(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, colorTexture);
    }

    public void bindDepthTexture(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
    }

    /**
     * Takes away whatever texture is bound to the unit. An image must not stay bound for reading
     * when a later pass draws into it.
     */
    public static void unbindTexture(int unit) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
    }

    /**
     * Copies the colour image into {@code out} as BGRA bytes, bottom row first.
     * {@code out} must hold {@code width * height * 4} bytes.
     */
    public void readPixelsBgra(ByteBuffer out) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, out);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Format format() {
        return format;
    }

    public float aspectRatio() {
        return (float) width / (float) height;
    }

    @Override
    public void close() {
        GL30.glDeleteFramebuffers(framebuffer);
        GL11.glDeleteTextures(colorTexture);
        if (depthTexture != 0) {
            GL30.glDeleteFramebuffers(framebufferWithoutDepth);
            GL11.glDeleteTextures(depthTexture);
        }
    }

    private int createFramebuffer(int depth) {
        int id = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, id);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D,
                colorTexture, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D,
                depth, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            logger.error("Framebuffer {}x{} is incomplete (status 0x{})", width, height, Integer.toHexString(status));
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        return id;
    }

    private int createTexture(int internalFormat, int format, int type) {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, format, type, (ByteBuffer) null);
        // Linear filtering also for depth: the post-process effects read depth between texels.
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        return texture;
    }
}
