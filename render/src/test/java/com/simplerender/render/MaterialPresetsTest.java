package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Light;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class MaterialPresetsTest {
    private static final int COLUMNS = 6;
    private static final float SPACING = 1.15f;

    /** Every preset on a ball. The first image, in sunlight, is only to look at. */
    @Test
    void presetsDoNotReflectMoreLightThanTheyGet() {
        Scene scene = new Scene(new Camera(new Vector3f(0, 0, 4.6f)));
        MaterialPreset[] presets = MaterialPreset.values();
        int rows = (presets.length + COLUMNS - 1) / COLUMNS;
        for (int i = 0; i < presets.length; i++) {
            scene.add(SceneObject.mesh(presets[i].name(), PrimitiveMeshes.sphere(0.5f), presets[i].material(), null)
                    .withTransform(Transform.at((i % COLUMNS - (COLUMNS - 1) / 2.0f) * SPACING,
                            ((rows - 1) / 2.0f - i / COLUMNS) * SPACING, 0)));
        }
        try (TestRenderer renderer = new TestRenderer(1800, 1200)) {
            scene.setEnvironment(Environment.DEFAULT);
            SceneObject sun = SceneObject.light("Sun", Transform.IDENTITY.withRotation(new Vector3f(50, -40, 0)),
                    Light.defaults(Light.Type.SUN));
            scene.add(sun);
            renderer.render(scene.snapshot(), "material-presets");

            // A white room: a ball that sent back all of the light would be as bright as the walls.
            scene.remove(sun.id());
            scene.setEnvironment(Environment.DEFAULT.with(e -> {
                e.kind = Environment.Kind.COLOR;
                e.color = new Vector3f(0.5f, 0.5f, 0.5f);
            }));
            renderer.setPostProcess(withoutEffects());
            BufferedImage image = renderer.render(scene.snapshot(), "material-presets-white-room");
            int wall = image.getRGB(0, 0) & 255;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int rgb = image.getRGB(x, y);
                    int brightest = Math.max(rgb >> 16 & 255, Math.max(rgb >> 8 & 255, rgb & 255));
                    assertTrue(brightest <= wall + 3,
                            "%d at (%d, %d), the wall is %d".formatted(brightest, x, y, wall));
                }
            }
        }
    }

    private static PostProcessSettings withoutEffects() {
        PostProcessSettings settings = new PostProcessSettings();
        settings.toneMapping = false;
        settings.bloom = false;
        settings.vignette = false;
        settings.ssao = false;
        return settings;
    }
}
