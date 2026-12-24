package com.simplerender.asset;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Writes the Radiance {@code .hdr} format: the counterpart of {@link RadianceHdrReader}. */
final class RadianceHdrWriter {
    /** A shorter row of equal bytes takes no less room as a run. */
    private static final int MIN_RUN = 4;
    private static final int MAX_RUN = 127;
    private static final int MAX_LITERALS = 128;

    private RadianceHdrWriter() {
    }

    static byte[] write(HdrImage image) {
        int width = image.width();
        float[] rgb = image.rgb();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String header = "#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y " + image.height() + " +X " + width + "\n";
        out.writeBytes(header.getBytes(StandardCharsets.US_ASCII));
        boolean encoded = width >= 8 && width <= 0x7fff; // the widths that have a row header
        byte[] row = new byte[width * 4]; // all red values, then green, blue and exponents
        for (int y = 0; y < image.height(); y++) {
            for (int x = 0; x < width; x++) {
                toBytes(rgb, (y * width + x) * 3, row, x, width);
            }
            if (encoded) {
                out.write(2);
                out.write(2);
                out.write(width >> 8);
                out.write(width);
                for (int channel = 0; channel < 4; channel++) {
                    encode(row, channel * width, width, out);
                }
            } else {
                for (int x = 0; x < width; x++) {
                    for (int channel = 0; channel < 4; channel++) {
                        out.write(row[channel * width + x]);
                    }
                }
            }
        }
        return out.toByteArray();
    }

    /** One pixel as three mantissas with a shared exponent, chosen for the brightest of the three. */
    private static void toBytes(float[] rgb, int from, byte[] row, int x, int width) {
        float brightest = Math.max(rgb[from], Math.max(rgb[from + 1], rgb[from + 2]));
        if (!(brightest > 0.0f)) {
            for (int channel = 0; channel < 4; channel++) {
                row[channel * width + x] = 0;
            }
            return;
        }
        // As a double, so that also the tiniest values have their true exponent.
        int exponent = Math.clamp(Math.getExponent((double) brightest) + 129, 1, 255);
        for (int channel = 0; channel < 3; channel++) {
            float mantissa = Math.scalb(rgb[from + channel], 8 + 128 - exponent);
            row[channel * width + x] = (byte) Math.clamp((int) mantissa, 0, 255);
        }
        row[3 * width + x] = (byte) exponent;
    }

    /** Run-length encoding: a count above 128 repeats one byte, any other one is followed by that many bytes. */
    private static void encode(byte[] row, int start, int width, ByteArrayOutputStream out) {
        int end = start + width;
        int at = start;
        while (at < end) {
            int run = runLength(row, at, end);
            if (run >= MIN_RUN) {
                out.write(128 + run);
                out.write(row[at]);
                at += run;
                continue;
            }
            int next = at + 1;
            while (next < end && next - at < MAX_LITERALS && runLength(row, next, end) < MIN_RUN) {
                next++;
            }
            out.write(next - at);
            out.write(row, at, next - at);
            at = next;
        }
    }

    private static int runLength(byte[] row, int at, int end) {
        int length = 1;
        while (at + length < end && length < MAX_RUN && row[at + length] == row[at]) {
            length++;
        }
        return length;
    }
}
