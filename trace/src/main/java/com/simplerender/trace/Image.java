package com.simplerender.trace;

import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;

/**
 * The pixels of a texture, read on the CPU like the GPU does, but without mipmaps: a path tracer takes many samples
 * for every pixel anyway. Make one for each {@link TextureData} and share it, because it copies the pixels.
 */
public final class Image {
    /** Linear value of every sRGB byte. */
    private static final float[] SRGB = new float[256];
    private static final float[] LINEAR = new float[256];

    static {
        for (int i = 0; i < 256; i++) {
            double value = i / 255.0;
            LINEAR[i] = (float) value;
            SRGB[i] = (float) (value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4));
        }
    }

    private final int width;
    private final int height;
    private final byte[] rgba;
    private final float[] colorTable;

    public Image(TextureData texture) {
        width = texture.width();
        height = texture.height();
        rgba = texture.rgba();
        colorTable = texture.colorSpace() == TextureColorSpace.SRGB ? SRGB : LINEAR;
    }

    /**
     * Reads the image at a place; (0, 0) is its top left corner and (1, 1) the bottom right one.
     *
     * @param result gets red, green, blue and alpha, all linear
     */
    public void sample(SamplerData sampler, float u, float v, float[] result) {
        double x = (Float.isFinite(u) ? u : 0.0f) * (double) width;
        double y = (Float.isFinite(v) ? v : 0.0f) * (double) height;
        if (sampler.magFilter() == SamplerData.NEAREST) {
            read((long) Math.floor(x), (long) Math.floor(y), sampler, 1.0f, result, true);
            return;
        }
        // The value of a pixel belongs to its middle.
        long left = (long) Math.floor(x - 0.5);
        long top = (long) Math.floor(y - 0.5);
        float right = (float) (x - 0.5 - left);
        float bottom = (float) (y - 0.5 - top);
        read(left, top, sampler, (1.0f - right) * (1.0f - bottom), result, true);
        read(left + 1, top, sampler, right * (1.0f - bottom), result, false);
        read(left, top + 1, sampler, (1.0f - right) * bottom, result, false);
        read(left + 1, top + 1, sampler, right * bottom, result, false);
    }

    private void read(long x, long y, SamplerData sampler, float weight, float[] result, boolean first) {
        int at = (wrap(y, height, sampler.wrapT()) * width + wrap(x, width, sampler.wrapS())) * 4;
        for (int channel = 0; channel < 4; channel++) {
            float value = (channel == 3 ? LINEAR : colorTable)[rgba[at + channel] & 0xFF] * weight;
            result[channel] = first ? value : result[channel] + value;
        }
    }

    private static int wrap(long pixel, int size, int mode) {
        return switch (mode) {
            case SamplerData.CLAMP_TO_EDGE -> (int) Math.clamp(pixel, 0L, size - 1L);
            case SamplerData.MIRRORED_REPEAT -> {
                int inPair = (int) Math.floorMod(pixel, 2L * size);
                yield inPair < size ? inPair : 2 * size - 1 - inPair;
            }
            default -> (int) Math.floorMod(pixel, (long) size);
        };
    }
}
