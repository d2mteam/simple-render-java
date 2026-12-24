package com.simplerender.asset;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * An image with unclamped linear colour values, used as a 360° environment map
 * (equirectangular: the width covers 360° around, the height 180° from top to bottom). The
 * middle of the image is the view along -Z, its right half continues towards +X.
 */
public final class HdrImage {
    private final int width;
    private final int height;
    private final float[] rgb;

    /** @param rgb {@code width * height * 3} values, top row first. Kept, not copied. */
    public HdrImage(int width, int height, float[] rgb) {
        if (width <= 0 || height <= 0 || rgb.length != width * height * 3) {
            throw new IllegalArgumentException("Expected " + width + "x" + height + "x3 values, got " + rgb.length);
        }
        this.width = width;
        this.height = height;
        this.rgb = rgb;
    }

    /**
     * Reads a Radiance {@code .hdr} file.
     *
     * @throws IOException if the file cannot be read or is not a valid {@code .hdr} image
     */
    public static HdrImage load(Path file) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            return read(in);
        }
    }

    /** Like {@link #load}, from the contents of a {@code .hdr} file. */
    public static HdrImage read(InputStream in) throws IOException {
        return RadianceHdrReader.read(in);
    }

    /** The contents of a {@code .hdr} file. The values of an image that was read from one stay exactly the same. */
    public byte[] toRadiance() {
        return RadianceHdrWriter.write(this);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The pixels themselves, not a copy: treat as read-only. */
    public float[] rgb() {
        return rgb;
    }
}
