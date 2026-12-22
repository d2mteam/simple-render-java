package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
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

/** Renders whole lit scenes. Look at {@code render/build/renders/lighting_*.png} for the look. */
class LightingTest {
    private static final Vector3f ONE = Vector3f.ONE;

    @Test
    void sunLightsSpheresAndCastsShadowOnFloor() {
        Environment sky = Environment.DEFAULT.with(e -> {
            e.sunElevationDegrees = 35;
            e.sunAzimuthDegrees = -60;
        });
        Scene scene = spheresOnFloor(sky);
        scene.add(SceneObject.light("Sun", lamp(sky.sunDirection().scale(-1), Vector3f.ZERO),
                Light.defaults(Light.Type.SUN)));
        try (TestRenderer renderer = plainRenderer()) {
            BufferedImage image = renderer.render(scene.snapshot(), "lighting_sky");
            double sunny = TestRenderer.brightness(image, 0.2, 0.9);
            double shadow = TestRenderer.brightness(image, 0.73, 0.77); // right of the last sphere
            assertTrue(sunny > shadow * 1.2, "floor in sun " + sunny + ", in shadow " + shadow);
        }
    }

    @Test
    void pointSpotAndAreaLightsLightARoom() {
        Environment dark = Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = new Vector3f(0.01f, 0.012f, 0.02f);
        });
        Scene scene = spheresOnFloor(dark);
        scene.add(SceneObject.light("Point", Transform.at(-3.5f, 2.2f, 1.0f),
                Light.defaults(Light.Type.POINT).with(l -> l.color = new Vector3f(1.0f, 0.6f, 0.3f))));
        scene.add(SceneObject.light("Spot", lamp(new Vector3f(-0.4f, -1, -0.3f), new Vector3f(3.5f, 4.0f, 2.0f)),
                Light.defaults(Light.Type.SPOT).with(l -> {
                    l.color = new Vector3f(0.4f, 0.7f, 1.0f);
                    l.intensity = 40;
                    l.outerAngleDegrees = 35;
                })));
        scene.add(SceneObject.light("Area", Transform.at(0, 2.5f, -1.5f).withScale(new Vector3f(1.5f, 1, 0.8f)),
                Light.defaults(Light.Type.AREA)));
        try (TestRenderer renderer = plainRenderer()) {
            BufferedImage image = renderer.render(scene.snapshot(), "lighting_lamps");
            assertTrue(TestRenderer.brightness(image, 0.72, 0.83) > 40, "the spot lights the floor");
        }
    }

    @Test
    void debugShaderStillDrawsNormals() {
        Scene scene = spheresOnFloor(Environment.DEFAULT);
        try (TestRenderer renderer = new TestRenderer(640, 360, "debug_mesh")) {
            BufferedImage image = renderer.render(scene.snapshot(), "lighting_normals");
            int floor = image.getRGB(320, 330);
            assertTrue((floor >> 8 & 255) > (floor >> 16 & 255) + 15, "the floor's normal points up: green");
        }
    }

    /** Without grain and vignette, which would hide what the lighting does. */
    private static TestRenderer plainRenderer() {
        TestRenderer renderer = new TestRenderer(1280, 720);
        PostProcessSettings settings = new PostProcessSettings();
        settings.filmGrain = false;
        settings.vignette = false;
        renderer.setPostProcess(settings);
        return renderer;
    }

    /** A grid of spheres: roughness grows to the right, metals are in the lower rows. */
    private static Scene spheresOnFloor(Environment environment) {
        Camera camera = new Camera(new Vector3f(0, 3.2f, 7.5f));
        camera.rotate(0, -9);
        Scene scene = new Scene(camera);
        scene.setEnvironment(environment);
        MaterialData floor = MaterialData.DEFAULT.with(m -> {
            m.baseColor = new Vector3f(0.35f, 0.35f, 0.35f);
            m.roughness = 0.8f;
        });
        scene.add(SceneObject.mesh("floor", PrimitiveMeshes.plane(40), floor, null));
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 5; column++) {
                float metallic = row * 0.5f;
                float roughness = 0.05f + column * 0.2375f;
                MaterialData material = MaterialData.DEFAULT.with(m -> {
                    m.baseColor = new Vector3f(0.9f, 0.55f, 0.25f);
                    m.metallic = metallic;
                    m.roughness = roughness;
                });
                scene.add(SceneObject.mesh("ball", PrimitiveMeshes.sphere(0.5f), material, null)
                        .withTransform(Transform.at((column - 2) * 1.2f, 0.5f, (row - 1) * -1.3f)));
            }
        }
        return scene;
    }

    /** A light at {@code position} that shines along {@code direction}: its local -Y axis points that way. */
    private static Transform lamp(Vector3f direction, Vector3f position) {
        Vector3f d = direction.normalize();
        float rotateX = (float) Math.toDegrees(Math.acos(-d.y()));
        float rotateY = (float) Math.toDegrees(Math.atan2(-d.x(), -d.z()));
        return new Transform(position, new Vector3f(rotateX, rotateY, 0), ONE);
    }
}
