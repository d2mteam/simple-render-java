package com.simplerender.scene;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.ProceduralTexture;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.UvTransform;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import java.util.List;

/** What a new scene starts with. */
public final class DefaultScene {
    private static final float FLOOR_SIZE = 20.0f;

    private DefaultScene() {
    }

    /** A sun, a floor and a cube standing on it. */
    public static List<SceneObject> objects() {
        return List.of(sun(), floor(), cube());
    }

    /** The default objects, but the cube only if wanted; the camera looks at the middle. */
    public static void setUp(Scene scene, boolean withCube) {
        scene.addAll(withCube ? objects() : objects().subList(0, 2));
        scene.lookAt(new Vector3f(3.2f, 2.4f, 4.2f), new Vector3f(0.0f, 0.4f, 0.0f));
    }

    /** Shines from where the default sky shows its sun. */
    private static SceneObject sun() {
        Environment sky = Environment.DEFAULT;
        Vector3f rotation = new Vector3f(90.0f - sky.sunElevationDegrees(), sky.sunAzimuthDegrees(), 0.0f);
        return SceneObject.light("Sun", Transform.at(2.5f, 4.0f, 0.0f).withRotation(rotation),
                Light.defaults(Light.Type.SUN));
    }

    /** Its squares are 1 unit wide, which gives a feeling for size and distance. */
    private static SceneObject floor() {
        ProceduralTexture squares = ProceduralTexture.defaults(ProceduralTexture.Kind.CHECKER).with(d -> {
            d.colorA = new Vector3f(0.36f, 0.36f, 0.37f);
            d.colorB = new Vector3f(0.27f, 0.27f, 0.28f);
        });
        float tiling = FLOOR_SIZE / squares.scale();
        TextureSlot slot = TextureSlot.generated(squares, TextureMap.BASE_COLOR)
                .withUvTransform(new UvTransform(0.0f, 0.0f, tiling, tiling, 0.0f));
        MaterialData material = MaterialData.DEFAULT
                .with(d -> {
                    d.baseColor = Vector3f.ONE;
                    d.roughness = 0.75f;
                })
                .withTexture(TextureMap.BASE_COLOR, slot);
        return SceneObject.mesh("Floor", PrimitiveMeshes.plane(FLOOR_SIZE), material, null);
    }

    private static SceneObject cube() {
        MaterialData material = MaterialData.DEFAULT.with(d -> {
            d.baseColor = new Vector3f(0.72f, 0.24f, 0.09f);
            d.roughness = 0.4f;
        });
        return SceneObject.mesh("Cube", PrimitiveMeshes.cube(1.0f), material, null)
                .withTransform(Transform.at(0.0f, 0.5f, 0.0f));
    }
}
