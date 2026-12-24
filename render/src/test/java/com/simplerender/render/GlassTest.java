package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class GlassTest {
    /** A glass ball in front of a wall that is red above and blue below. */
    @Test
    void ballShowsWhatIsBehindItUpsideDown() {
        try (TestRenderer renderer = new TestRenderer(320, 320)) {
            BufferedImage solid = renderer.render(scene(MaterialPreset.GLASS.material()).snapshot(), "glass-ball");
            // The ball reaches from about 0.24 to 0.76 of the picture.
            assertTrue(blueness(solid, 0.5, 0.38) > 40, "blue at the top, " + blueness(solid, 0.5, 0.38));
            assertTrue(blueness(solid, 0.5, 0.62) < -40, "red at the bottom, " + blueness(solid, 0.5, 0.62));

            MaterialData air = MaterialPreset.GLASS.material().with(m -> m.ior = 1.0f);
            BufferedImage clear = renderer.render(scene(air).snapshot(), "glass-ball-ior-1");
            assertTrue(blueness(clear, 0.5, 0.38) < -40, "red above");
            assertTrue(blueness(clear, 0.5, 0.62) > 40, "blue below");
            double inside = TestRenderer.brightness(clear, 0.35, 0.4);
            double outside = TestRenderer.brightness(clear, 0.1, 0.4);
            assertTrue(Math.abs(inside - outside) < 6, "inside " + inside + ", outside " + outside);
        }
    }

    private static Scene scene(MaterialData ball) {
        Scene scene = new Scene(new Camera(new Vector3f(0, 0, 4)));
        scene.setEnvironment(Environment.DEFAULT.with(e -> e.kind = Environment.Kind.COLOR));
        scene.add(half("red", new Vector3f(0.7f, 0.02f, 0.02f), 5));
        scene.add(half("blue", new Vector3f(0.02f, 0.02f, 0.7f), -5));
        scene.add(SceneObject.mesh("ball", PrimitiveMeshes.sphere(1.2f), ball, null));
        return scene;
    }

    /** One half of the wall, with a light of its own so that no lamp is needed. */
    private static SceneObject half(String name, Vector3f color, float y) {
        MaterialData material = MaterialData.DEFAULT.with(m -> {
            m.baseColor = Vector3f.ZERO;
            m.specular = 0.0f;
            m.emissiveColor = color;
            m.emissiveStrength = 1.0f;
        });
        return SceneObject.mesh(name, PrimitiveMeshes.plane(10), material, null)
                .withTransform(Transform.at(0, y, -3).withRotation(new Vector3f(90, 0, 0)));
    }

    private static int blueness(BufferedImage image, double x, double y) {
        int rgb = image.getRGB((int) (x * image.getWidth()), (int) (y * image.getHeight()));
        return (rgb & 255) - (rgb >> 16 & 255);
    }
}
