package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import com.simplerender.particle.EmitterPreset;
import com.simplerender.scene.Camera;
import com.simplerender.scene.DefaultScene;
import com.simplerender.scene.Environment;
import com.simplerender.scene.InputState;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class ParticlePassTest {
    /** The four presets side by side, after six simulated seconds, next to a cube on a floor. */
    @Test
    void presetsAfterAFewSeconds() {
        Scene scene = floorAndCube();
        scene.add(SceneObject.emitter("fire", Transform.at(-3.5f, 0, 0), EmitterPreset.FIRE.settings()));
        scene.add(SceneObject.emitter("smoke", Transform.at(-1.5f, 0, 0), EmitterPreset.SMOKE.settings()));
        scene.add(SceneObject.emitter("sparks", Transform.at(1.5f, 0.5f, 0), EmitterPreset.SPARKS.settings()));
        scene.add(SceneObject.emitter("snow", Transform.at(0, 4, -1), EmitterPreset.SNOW.settings()));
        for (int frame = 0; frame < 6 * 60; frame++) {
            scene.update(1.0f / 60, InputState.IDLE);
        }
        try (TestRenderer renderer = new TestRenderer(1280, 720)) {
            BufferedImage image = renderer.render(scene.snapshot(), "particles");
            assertTrue(image.getWidth() > 0);
        }
    }

    /** Every effect on, at an odd size, at 1x1, and back: this must neither crash nor leak. */
    @Test
    void resizingWithEveryEffectOn() {
        Scene scene = floorAndCube();
        PostProcessSettings all = new PostProcessSettings();
        all.depthOfField = true;
        all.motionBlur = true;
        all.filmGrain = true;
        try (TestRenderer renderer = new TestRenderer(1280, 720)) {
            renderer.setPostProcess(all);
            renderer.render(scene.snapshot(), "all-effects");
            renderer.resize(1, 1);
            renderer.render(scene.snapshot(), "tiny");
            renderer.resize(333, 211);
            BufferedImage image = renderer.render(scene.snapshot(), "odd-size");
            assertEquals(333, image.getWidth());
        }
    }

    /** A grey floor with a cube on it, lit by the sun, seen from 8 m away. */
    static Scene floorAndCube() {
        Camera camera = new Camera(new Vector3f(0, 2.0f, 8));
        camera.rotate(0, -10);
        Scene scene = new Scene(camera);
        scene.setEnvironment(Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = new Vector3f(0.12f, 0.16f, 0.24f);
        }));
        scene.addAll(DefaultScene.objects());
        MaterialData grey = MaterialData.DEFAULT.with(m -> m.baseColor = new Vector3f(0.18f, 0.18f, 0.18f));
        scene.add(SceneObject.mesh("floor", PrimitiveMeshes.plane(30), grey, null));
        scene.add(SceneObject.mesh("cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null)
                .withTransform(Transform.at(0, 0.5f, 1.5f)));
        return scene;
    }
}
