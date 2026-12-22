package com.simplerender.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class TextureDataTest {
    @Test
    void keepsTheStoredValuesOfGreyImages() throws IOException {
        // BufferedImage.getRGB would return 188 here.
        assertArrayEquals(rgba(128, 128, 128, 255), decode(greyImage(BufferedImage.TYPE_BYTE_GRAY, 128), "png"));
        assertArrayEquals(rgba(128, 128, 128, 255), decode(greyImage(BufferedImage.TYPE_BYTE_GRAY, 128), "jpg"));
        assertArrayEquals(rgba(128, 128, 128, 255), decode(greyImage(BufferedImage.TYPE_USHORT_GRAY, 0x8080), "png"));
    }

    @Test
    void readsColourAlphaAndPaletteImages() throws IOException {
        assertArrayEquals(rgba(10, 20, 30, 128), decode(image(BufferedImage.TYPE_INT_ARGB, 0x800A141E), "png"));
        assertArrayEquals(rgba(10, 20, 30, 255), decode(image(BufferedImage.TYPE_INT_RGB, 0xFF0A141E), "bmp"));
        byte[][] palette = { { 10, 10 }, { 20, 20 }, { 30, 30 } };
        BufferedImage indexed = new BufferedImage(1, 1, BufferedImage.TYPE_BYTE_BINARY,
                new IndexColorModel(1, 2, palette[0], palette[1], palette[2]));
        assertArrayEquals(rgba(10, 20, 30, 255), decode(indexed, "gif"));
    }

    @Test
    void refusesOtherFiles() {
        assertThrows(IOException.class, () -> TextureData.decode(new byte[] { 1, 2, 3 }, TextureColorSpace.SRGB));
    }

    private static BufferedImage greyImage(int type, int value) {
        BufferedImage image = new BufferedImage(1, 1, type);
        image.getRaster().setSample(0, 0, 0, value);
        return image;
    }

    private static BufferedImage image(int type, int argb) {
        BufferedImage image = new BufferedImage(1, 1, type);
        image.setRGB(0, 0, argb);
        return image;
    }

    private static byte[] decode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        ImageIO.write(image, format, file);
        return TextureData.decode(file.toByteArray(), TextureColorSpace.LINEAR).rgba();
    }

    private static byte[] rgba(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }
}
