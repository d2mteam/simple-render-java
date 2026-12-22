package com.simplerender.render;

import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.SceneSnapshot;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Assumptions;

/**
 * Renders snapshots to images, for tests that check real pixels. The test is skipped on a
 * machine without OpenGL. Every image is also saved as {@code render/build/renders/<name>.png}
 * to look at.
 */
final class TestRenderer implements AutoCloseable {
    private final Renderer renderer;

    TestRenderer(int width, int height, String shader) {
        Renderer created = null;
        try {
            created = new Renderer(shader);
        } catch (IllegalStateException e) {
            // Only a missing display or driver is a reason to skip; a broken shader is a failure.
            Assumptions.assumeFalse(String.valueOf(e.getMessage()).startsWith("Could not"), e.getMessage());
            throw e;
        }
        renderer = created;
        renderer.resize(width, height);
    }

    TestRenderer(int width, int height) {
        this(width, height, ShaderLibrary.DEFAULT_SCENE_SHADER);
    }

    void resize(int width, int height) {
        renderer.resize(width, height);
    }

    void setPostProcess(PostProcessSettings settings) {
        renderer.setPostProcessSettings(settings);
    }

    BufferedImage render(SceneSnapshot scene, String name) {
        BufferedImage[] result = new BufferedImage[1];
        renderer.render(scene, (pixels, width, height) -> {
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int i = ((height - 1 - y) * width + x) * 4;
                    image.setRGB(x, y, (pixels.get(i + 2) & 255) << 16 | (pixels.get(i + 1) & 255) << 8
                            | pixels.get(i) & 255);
                }
            }
            result[0] = image;
        });
        try {
            Path file = Path.of("build/renders", name + ".png");
            Files.createDirectories(file.getParent());
            ImageIO.write(result[0], "png", file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result[0];
    }

    /** Average brightness (0 to 255) of a square of pixels around a point given as 0..1 of the image size. */
    static double brightness(BufferedImage image, double x, double y) {
        int cx = (int) (x * image.getWidth());
        int cy = (int) (y * image.getHeight());
        double sum = 0;
        int count = 0;
        for (int py = Math.max(cy - 3, 0); py <= Math.min(cy + 3, image.getHeight() - 1); py++) {
            for (int px = Math.max(cx - 3, 0); px <= Math.min(cx + 3, image.getWidth() - 1); px++) {
                int rgb = image.getRGB(px, py);
                sum += ((rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255)) / 3.0;
                count++;
            }
        }
        return sum / count;
    }

    @Override
    public void close() {
        renderer.close();
    }
}
