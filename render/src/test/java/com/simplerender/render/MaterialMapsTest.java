package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.TextureSlot.Channel;
import com.simplerender.asset.UvTransform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Light;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

/** Renders one square per map feature and checks where light and colours end up. */
class MaterialMapsTest {
    private static final SamplerData PIXELS = new SamplerData(SamplerData.NEAREST, SamplerData.NEAREST,
            SamplerData.REPEAT, SamplerData.REPEAT);
    private static final float SPACING = 2.5f;
    private static final float DISTANCE = 2.5f;
    /** Half the height of the view at the squares: the field of view is 60 degrees. */
    private static final float HALF_HEIGHT = DISTANCE * (float) Math.tan(Math.toRadians(30));

    @Test
    void mapsChangeTheSurfaceAsDocumented() {
        Camera camera = new Camera(new Vector3f(0, 0, DISTANCE));
        Scene scene = new Scene(camera);
        scene.setEnvironment(Environment.DEFAULT.with(e -> e.kind = Environment.Kind.COLOR));
        // The sun shines from the top right, behind the camera.
        scene.add(SceneObject.light("Sun", Transform.IDENTITY.withRotation(new Vector3f(45, 40, 0)),
                Light.defaults(Light.Type.SUN)));

        // 2x2 normal map: right, left / up, down (each leans that way).
        TextureData bumps = new TextureData(2, 2, pixels(
                255, 128, 128, 255, 0, 128, 128, 255, 128, 255, 128, 255, 128, 0, 128, 255));
        // Top left to bottom right: red, green, blue, white.
        TextureData colours = new TextureData(2, 2, pixels(
                255, 0, 0, 255, 0, 255, 0, 255, 0, 0, 255, 255, 255, 255, 255, 255), TextureColorSpace.SRGB);
        TextureData leanRight = new TextureData(1, 1, pixels(255, 128, 128, 255));
        TextureData halves = new TextureData(2, 1, pixels(255, 255, 255, 0, 255, 255, 255, 255),
                TextureColorSpace.SRGB);
        TextureData halfAlpha = new TextureData(2, 1, pixels(0, 128, 0, 255, 0, 255, 0, 255));

        MaterialData flat = MaterialData.DEFAULT.with(m -> m.baseColor = new Vector3f(0.5f, 0.5f, 0.5f));
        addSquare(scene, 0, flat.withTexture(TextureMap.NORMAL, slot(bumps, UvTransform.IDENTITY, Channel.RED)));
        addSquare(scene, 1, MaterialData.DEFAULT.withTexture(TextureMap.BASE_COLOR,
                slot(colours, new UvTransform(0, 0, 1, 1, 90), Channel.RED)));
        addSquare(scene, 2, flat.withTexture(TextureMap.NORMAL,
                slot(leanRight, new UvTransform(0, 0, 1, 1, 90), Channel.RED)));
        addSquare(scene, 3, MaterialData.DEFAULT.with(m -> m.alphaMode = AlphaMode.MASK)
                .withTexture(TextureMap.BASE_COLOR, slot(halves, UvTransform.IDENTITY, Channel.RED)));
        addSquare(scene, 4, MaterialData.DEFAULT.with(m -> m.alphaMode = AlphaMode.BLEND)
                .withTexture(TextureMap.ALPHA, slot(halfAlpha, UvTransform.IDENTITY, Channel.GREEN)));

        try (TestRenderer renderer = new TestRenderer(1000, 200)) {
            BufferedImage image = renderer.render(scene.snapshot(), "material-maps");

            // Square 0: top left leans right, top right leans left, bottom left leans up, bottom right down.
            double right = brightness(image, 0, -0.5f, 0.5f);
            double left = brightness(image, 0, 0.5f, 0.5f);
            double up = brightness(image, 0, -0.5f, -0.5f);
            double down = brightness(image, 0, 0.5f, -0.5f);
            assertTrue(right > left + 10 && up > down + 10,
                    "normal map: " + right + " " + left + " " + up + " " + down);

            assertTrue(isMostly(image, 1, 0.5f, 0.5f, 0), "red moves from the top left to the top right");
            assertTrue(isMostly(image, 1, -0.5f, 0.5f, 2), "blue moves from the bottom left to the top left");

            double rotated = brightness(image, 2, 0.0f, 0.0f); // leans right, turned clockwise: leans down
            assertTrue(rotated < right - 10, "a rotated normal map leans with the image: " + rotated + " < " + right);

            double background = brightness(image, 3, -0.5f, 0.0f);
            assertTrue(Math.abs(background - brightness(image, 3, -1.25f, 0.0f)) < 8, "cut out part");
            assertTrue(brightness(image, 3, 0.5f, 0.0f) > background + 30, "kept part");
            double blended = brightness(image, 4, -0.5f, 0.0f);
            double opaque = brightness(image, 4, 0.5f, 0.0f);
            assertTrue(blended > background + 10 && blended < opaque - 10, "half transparent");
        }
    }

    private static void addSquare(Scene scene, int index, MaterialData material) {
        Transform transform = new Transform(new Vector3f((index - 2) * SPACING, 0, 0), new Vector3f(90, 0, 0),
                Vector3f.ONE);
        scene.add(SceneObject.mesh("square " + index, PrimitiveMeshes.plane(2), material, null)
                .withTransform(transform));
    }

    private static TextureSlot slot(TextureData texture, UvTransform transform, Channel channel) {
        return new TextureSlot(texture, PIXELS, 0, transform, channel, null);
    }

    /** Brightness at a point on square {@code index}, given in metres to the right and up from its centre. */
    private static double brightness(BufferedImage image, int index, float right, float up) {
        return TestRenderer.brightness(image, pixelX(index, right), pixelY(up));
    }

    /** True if colour channel {@code channel} (0 red, 1 green, 2 blue) is by far the strongest at that point. */
    private static boolean isMostly(BufferedImage image, int index, float right, float up, int channel) {
        int rgb = image.getRGB((int) (pixelX(index, right) * image.getWidth()),
                (int) (pixelY(up) * image.getHeight()));
        int[] c = { rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255 };
        return c[channel] > 2 * c[(channel + 1) % 3] && c[channel] > 2 * c[(channel + 2) % 3];
    }

    private static double pixelX(int index, float right) {
        return 0.5 + ((index - 2) * SPACING + right) / (2 * HALF_HEIGHT * 5); // the image is 5 times as wide as high
    }

    private static double pixelY(float up) {
        return 0.5 - up / (2 * HALF_HEIGHT);
    }

    private static byte[] pixels(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }
}
