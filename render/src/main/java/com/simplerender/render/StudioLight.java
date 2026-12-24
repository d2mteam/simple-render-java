package com.simplerender.render;

import com.simplerender.asset.HdrImage;
import com.simplerender.scene.Environment;
import com.simplerender.scene.SceneSnapshot;
import java.util.List;

/**
 * The light of the view mode {@code MATERIAL}: a grey room with three large lamps, which every mirroring surface
 * shows. A material looks the same in it whatever lamps and environment the scene has.
 */
final class StudioLight {
    private static final int WIDTH = 256;
    private static final int HEIGHT = WIDTH / 2;
    /** Seen from the scene, in front to the left, to the right, and behind. */
    private static final List<Lamp> LAMPS = List.of(
            new Lamp(-155, 42, 28, 20, 5.0f), new Lamp(100, 22, 24, 26, 1.6f), new Lamp(-25, 40, 36, 14, 2.4f));
    private static final Environment ROOM = Environment.DEFAULT.with(e -> {
        e.kind = Environment.Kind.HDRI;
        e.hdri = image();
    });

    /**
     * A rectangle with soft borders. All angles are in degrees.
     *
     * @param azimuth    of the middle: 0 = -Z, 90 = +X
     * @param elevation  of the middle, above the horizon
     * @param halfWidth  from the middle to the side
     * @param brightness compared to a white wall in the light of 1
     */
    private record Lamp(float azimuth, float elevation, float halfWidth, float halfHeight, float brightness) {
        float seenAt(float atAzimuth, float atElevation) {
            double besides = Math.abs(Math.IEEEremainder(atAzimuth - azimuth, 360.0));
            return brightness * inside(besides, halfWidth) * inside(Math.abs(atElevation - elevation), halfHeight);
        }

        private static float inside(double distance, float half) {
            double t = Math.clamp((half - distance) / (half * 0.35), 0.0, 1.0);
            return (float) (t * t * (3.0 - 2.0 * t));
        }
    }

    private StudioLight() {
    }

    /** The scene in this light. */
    static SceneSnapshot on(SceneSnapshot scene) {
        return new SceneSnapshot(scene.camera(), ROOM, List.of(), scene.meshes(), scene.particles(),
                scene.editOverlay());
    }

    static boolean isOn(SceneSnapshot scene) {
        return scene.environment() == ROOM;
    }

    private static HdrImage image() {
        float[] rgb = new float[WIDTH * HEIGHT * 3];
        for (int i = 0; i < WIDTH * HEIGHT; i++) {
            float azimuth = (i % WIDTH + 0.5f) / WIDTH * 360.0f - 180.0f;
            float elevation = 90.0f - (i / WIDTH + 0.5f) / HEIGHT * 180.0f;
            float brightness = 0.22f + 0.14f * elevation / 90.0f; // the walls, darker towards the floor
            for (Lamp lamp : LAMPS) {
                brightness += lamp.seenAt(azimuth, elevation);
            }
            rgb[i * 3] = brightness;
            rgb[i * 3 + 1] = brightness;
            rgb[i * 3 + 2] = brightness;
        }
        return new HdrImage(WIDTH, HEIGHT, rgb);
    }
}
