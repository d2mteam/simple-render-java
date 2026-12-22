package com.simplerender.asset;

import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/**
 * CPU-side texture payload containing RGBA pixels and color space metadata.
 *
 * <p>{@link TextureData} is immutable and safe to pass between threads; it is
 * uploaded to the GPU by the renderer the first time a material using it is drawn.
 */
public final class TextureData {
    private final int width;
    private final int height;
    private final byte[] rgba;
    private final TextureColorSpace colorSpace;

    public TextureData(int width, int height, byte[] rgba) {
        this(width, height, rgba, TextureColorSpace.LINEAR);
    }

    public TextureData(int width, int height, byte[] rgba, TextureColorSpace colorSpace) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Texture dimensions must be positive");
        }
        if (rgba.length != width * height * 4) {
            throw new IllegalArgumentException("RGBA data size mismatch");
        }
        if (colorSpace == null) {
            throw new IllegalArgumentException("Color space is required");
        }
        this.width = width;
        this.height = height;
        this.rgba = Arrays.copyOf(rgba, rgba.length);
        this.colorSpace = colorSpace;
    }

    /**
     * Reads a PNG, JPEG, BMP or GIF file.
     *
     * @throws IOException if the file cannot be read or is in another format
     */
    public static TextureData load(Path file, TextureColorSpace colorSpace) throws IOException {
        return decode(Files.readAllBytes(file), colorSpace);
    }

    /** Like {@link #load}, for the contents of an image file that is already in memory. */
    public static TextureData decode(byte[] imageFile, TextureColorSpace colorSpace) throws IOException {
        // Given a plain InputStream, ImageIO would first copy it to a temporary file.
        BufferedImage image = ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(imageFile)));
        if (image == null) {
            throw new IOException("Not a supported image format");
        }
        return new TextureData(image.getWidth(), image.getHeight(), storedValues(image), colorSpace);
    }

    /**
     * The numbers in the image file as 8 bit RGBA. {@code BufferedImage.getRGB} is no replacement: it
     * makes grey images brighter, which would spoil every roughness, occlusion or height map.
     */
    private static byte[] storedValues(BufferedImage image) {
        if (image.getColorModel() instanceof IndexColorModel palette) {
            image = palette.convertToIntDiscrete(image.getRaster(), true);
        }
        Raster raster = image.getRaster();
        int width = image.getWidth();
        int height = image.getHeight();
        boolean grey = raster.getNumBands() < 3; // bands: grey, grey + alpha, RGB or RGBA
        byte[] rgba = new byte[width * height * 4];
        Arrays.fill(rgba, (byte) 255);
        int[] samples = null;
        for (int channel = 0; channel < 4; channel++) {
            int band = !grey ? channel : channel == 3 ? 1 : 0;
            if (band < raster.getNumBands()) {
                int max = (1 << raster.getSampleModel().getSampleSize(band)) - 1;
                samples = raster.getSamples(0, 0, width, height, band, samples);
                for (int i = 0; i < samples.length; i++) {
                    rgba[i * 4 + channel] = (byte) ((samples[i] * 255 + max / 2) / max);
                }
            }
        }
        return rgba;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The pixels, 4 bytes each, starting with the top row. */
    public byte[] rgba() {
        return Arrays.copyOf(rgba, rgba.length);
    }

    /** Puts the same bytes as {@link #rgba()} into {@code target}, without an extra copy. */
    public void writeTo(ByteBuffer target) {
        target.put(rgba);
    }

    public TextureColorSpace colorSpace() {
        return colorSpace;
    }

    public TextureData withColorSpace(TextureColorSpace colorSpace) {
        if (this.colorSpace == colorSpace) {
            return this;
        }
        return new TextureData(width, height, rgba, colorSpace);
    }
}
