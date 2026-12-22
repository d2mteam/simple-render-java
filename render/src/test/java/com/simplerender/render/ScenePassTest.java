package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.ProceduralTexture;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.scene.Camera;
import com.simplerender.scene.DefaultScene;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Transform;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class ScenePassTest {
    @Test
    void drawsLitObjectsOverTheBackground() {
        Camera camera = new Camera(new Vector3f(0, 2, 6));
        camera.rotate(0, -15);
        Scene scene = new Scene(camera);
        scene.setEnvironment(Environment.DEFAULT.with(e -> e.kind = Environment.Kind.COLOR));
        scene.addAll(DefaultScene.objects());
        MaterialData checker = MaterialData.DEFAULT.withTexture(TextureMap.BASE_COLOR, TextureSlot.generated(
                ProceduralTexture.defaults(ProceduralTexture.Kind.CHECKER), TextureMap.BASE_COLOR));
        scene.add(SceneObject.mesh("floor", PrimitiveMeshes.plane(8), checker, null));
        scene.add(SceneObject.mesh("ball", PrimitiveMeshes.sphere(1), MaterialData.DEFAULT, null)
                .withTransform(Transform.at(0, 1, 0)));
        try (TestRenderer renderer = new TestRenderer(640, 360)) {
            BufferedImage image = renderer.render(scene.snapshot(), "scene");
            double ball = TestRenderer.brightness(image, 0.5, 0.4);
            double background = TestRenderer.brightness(image, 0.1, 0.1);
            assertTrue(ball > background + 40, "ball " + ball + ", background " + background);
        }
    }
}
