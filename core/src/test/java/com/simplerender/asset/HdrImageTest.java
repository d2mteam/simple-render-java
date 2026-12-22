package com.simplerender.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HdrImageTest {
    private static final String HEADER = "#?RADIANCE\n# made by a test\nFORMAT=32-bit_rle_rgbe\nEXPOSURE=1.0\n\n";

    @TempDir
    Path folder;

    @Test
    void readsPlainPixels() throws IOException {
        // The value is mantissa / 256 * 2^(exponent - 128).
        HdrImage image = load(HEADER + "-Y 2 +X 2\n",
                128, 64, 0, 129, /**/ 0, 0, 0, 0,
                255, 128, 1, 138, /**/ 128, 128, 128, 120);
        assertEquals(2, image.width());
        assertEquals(2, image.height());
        assertArrayEquals(new float[] {
                1.0f, 0.5f, 0.0f, /**/ 0.0f, 0.0f, 0.0f,
                1020.0f, 512.0f, 4.0f, /**/ 1 / 512f, 1 / 512f, 1 / 512f }, image.rgb());
    }

    @Test
    void readsRunLengthEncodedRows() throws IOException {
        int[] row = {
                2, 2, 0, 8,
                128 + 8, 128,               // red: 8 times 128
                3, 0, 64, 128, 128 + 5, 32, // green: three single values, 5 times 32
                128 + 7, 0, 1, 128,         // blue: 7 times 0, one single value
                128 + 8, 129 };             // exponent: 8 times 129
        HdrImage image = load(HEADER + "-Y 1 +X 8\n", row);
        float[] rgb = image.rgb();
        assertArrayEquals(new float[] { 1, 0, 0, /**/ 1, 0.5f, 0, /**/ 1, 1, 0 }, Arrays.copyOf(rgb, 9));
        assertArrayEquals(new float[] { 1, 0.25f, 0, /**/ 1, 0.25f, 1 }, Arrays.copyOfRange(rgb, 18, 24));
    }

    @Test
    void explainsWhatIsWrongWithAFile() {
        assertFails("Not a Radiance", "\u0089PNG\r\n and more\n");
        assertFails("pixel format", "#?RADIANCE\nFORMAT=32-bit_rle_xyze\n\n-Y 1 +X 1\n");
        assertFails("orientation", HEADER + "+X 4 -Y 4\n");
        assertFails("size: 99999x2", HEADER + "-Y 2 +X 99999\n");
        assertFails("size: 4x0", HEADER + "-Y 0 +X 4\n");
        assertFails("ends too early", HEADER);
        assertFails("ends too early", HEADER + "-Y 1 +X 2\n", 128, 128, 128, 129, 128);
        assertFails("ends too early", HEADER + "-Y 1 +X 8\n", 2, 2, 0, 8, 128 + 8);
        assertFails("9 instead of 8", HEADER + "-Y 1 +X 8\n", 2, 2, 0, 9);
        assertFails("does not fit", HEADER + "-Y 1 +X 8\n", 2, 2, 0, 8, 128 + 9, 1);
        assertFails("does not fit", HEADER + "-Y 1 +X 8\n", 2, 2, 0, 8, 0, 1);
        assertFails("1991", HEADER + "-Y 1 +X 8\n", 128, 128, 128, 129, 1, 1, 1, 7);
        assertThrows(IOException.class, () -> HdrImage.load(folder.resolve("missing.hdr")));
    }

    private void assertFails(String expectedMessage, String text, int... bytes) {
        IOException e = assertThrows(IOException.class, () -> load(text, bytes));
        assertTrue(e.getMessage().contains(expectedMessage), e.getMessage());
    }

    private HdrImage load(String text, int... bytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(text.getBytes(StandardCharsets.ISO_8859_1));
        for (int b : bytes) {
            out.write(b);
        }
        Path file = Files.write(folder.resolve("test.hdr"), out.toByteArray());
        return HdrImage.load(file);
    }
}
