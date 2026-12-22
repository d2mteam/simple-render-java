package com.simplerender.asset;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Radiance {@code .hdr} format: a text header, then rows of pixels. A pixel is four
 * bytes (RGBE): three mantissas that share one exponent. Rows are either stored as they are or
 * run-length encoded, one channel after the other.
 */
final class RadianceHdrReader {
    private static final Pattern SIZE = Pattern.compile("-Y\\s+(\\d{1,9})\\s+\\+X\\s+(\\d{1,9})");
    private static final int MAX_LINE_LENGTH = 4096;
    /** Largest side most graphics cards accept; a damaged header can claim anything. */
    private static final int MAX_SIDE = 16384;

    private final DataInputStream in;

    private RadianceHdrReader(InputStream in) {
        this.in = new DataInputStream(in);
    }

    static HdrImage read(InputStream in) throws IOException {
        try {
            return new RadianceHdrReader(in).readImage();
        } catch (EOFException e) {
            throw new IOException("Damaged .hdr image: the file ends too early", e);
        }
    }

    private HdrImage readImage() throws IOException {
        if (!readLine().startsWith("#?")) {
            throw new IOException("Not a Radiance .hdr image");
        }
        for (String line = readLine(); !line.isEmpty(); line = readLine()) {
            if (line.startsWith("FORMAT=") && !line.equals("FORMAT=32-bit_rle_rgbe")) {
                throw new IOException("Unsupported .hdr pixel format: " + line);
            }
        }
        String sizeLine = readLine();
        Matcher size = SIZE.matcher(sizeLine);
        if (!size.matches()) {
            throw new IOException("Unsupported .hdr image size or orientation: " + sizeLine);
        }
        int height = Integer.parseInt(size.group(1));
        int width = Integer.parseInt(size.group(2));
        if (width == 0 || height == 0 || width > MAX_SIDE || height > MAX_SIDE) {
            throw new IOException("Unsupported .hdr image size: " + width + "x" + height);
        }

        float[] rgb = new float[width * height * 3];
        byte[] row = new byte[width * 4]; // all red values, then green, blue and exponents
        for (int y = 0; y < height; y++) {
            readRow(row, width);
            for (int x = 0; x < width; x++) {
                int exponent = row[3 * width + x] & 255;
                float scale = exponent == 0 ? 0.0f : Math.scalb(1.0f, exponent - 128 - 8);
                for (int c = 0; c < 3; c++) {
                    rgb[(y * width + x) * 3 + c] = (row[c * width + x] & 255) * scale;
                }
            }
        }
        return new HdrImage(width, height, rgb);
    }

    private void readRow(byte[] row, int width) throws IOException {
        byte[] first = new byte[4];
        in.readFully(first);
        // An encoded row starts with 2, 2 and its width. That is no valid pixel, so it is unambiguous.
        boolean encoded = first[0] == 2 && first[1] == 2 && first[2] >= 0 && width >= 8;
        if (!encoded) {
            readPlainRow(row, width, first);
            return;
        }
        int rowWidth = first[2] << 8 | first[3] & 255;
        if (rowWidth != width) {
            throw new IOException("Damaged .hdr image: a row is " + rowWidth + " instead of " + width + " pixels wide");
        }
        for (int channel = 0; channel < 4; channel++) {
            readEncodedChannel(row, channel * width, width);
        }
    }

    private void readPlainRow(byte[] row, int width, byte[] first) throws IOException {
        byte[] pixel = first;
        for (int x = 0; x < width; x++) {
            if (x > 0) {
                in.readFully(pixel);
            }
            if (pixel[0] == 1 && pixel[1] == 1 && pixel[2] == 1) {
                throw new IOException("Unsupported .hdr image: it uses the run-length encoding from before 1991");
            }
            for (int channel = 0; channel < 4; channel++) {
                row[channel * width + x] = pixel[channel];
            }
        }
    }

    private void readEncodedChannel(byte[] row, int start, int width) throws IOException {
        int x = 0;
        while (x < width) {
            int count = in.readUnsignedByte();
            boolean repeated = count > 128;
            if (repeated) {
                count -= 128;
            }
            if (count == 0 || x + count > width) {
                throw new IOException("Damaged .hdr image: a run of pixels does not fit its row");
            }
            if (repeated) {
                Arrays.fill(row, start + x, start + x + count, in.readByte());
            } else {
                in.readFully(row, start + x, count);
            }
            x += count;
        }
    }

    private String readLine() throws IOException {
        StringBuilder line = new StringBuilder();
        for (int c = in.readUnsignedByte(); c != '\n'; c = in.readUnsignedByte()) {
            if (line.length() == MAX_LINE_LENGTH) {
                throw new IOException("Not a Radiance .hdr image");
            }
            line.append((char) c);
        }
        return line.toString().strip();
    }
}
