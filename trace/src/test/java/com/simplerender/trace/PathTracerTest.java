package com.simplerender.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.HdrImage;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Light;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.SceneSnapshot.LightItem;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PathTracerTest {
    private static final int SIZE = 16;

    @Test
    void theHierarchyFindsTheSameHitsAsTryingEveryTriangle() {
        Random random = new Random(3);
        float[] vertices = new float[500 * 9];
        for (int i = 0; i < vertices.length; i += 9) {
            float[] corner = { random.nextFloat() * 10, random.nextFloat() * 10, random.nextFloat() * 10 };
            for (int k = 0; k < 9; k++) {
                vertices[i + k] = corner[k % 3] + random.nextFloat();
            }
        }
        Bvh tree = new Bvh(vertices, new boolean[500]);
        Bvh.Hit hit = new Bvh.Hit();
        int hits = 0;
        for (int ray = 0; ray < 500; ray++) {
            Vector3f from = new Vector3f(random.nextFloat() * 10, random.nextFloat() * 10, -2);
            Vector3f to = new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, 1).normalize();
            int nearest = -1;
            float distance = Float.MAX_VALUE;
            for (int i = 0; i < 500; i++) {
                float[] one = new float[9];
                System.arraycopy(vertices, i * 9, one, 0, 9);
                Bvh.Hit single = new Bvh.Hit();
                if (new Bvh(one, new boolean[1]).closest(single, from.x(), from.y(), from.z(), to.x(), to.y(), to.z(),
                        0, distance)) {
                    nearest = i;
                    distance = single.distance;
                }
            }
            boolean found = tree.closest(hit, from.x(), from.y(), from.z(), to.x(), to.y(), to.z(), 0,
                    Float.MAX_VALUE);
            assertEquals(nearest, found ? hit.triangle : -1);
            hits += found ? 1 : 0;
        }
        assertTrue(hits > 50, "the rays hit something: " + hits);
    }

    @Test
    void aWhiteBallInAWhiteRoomIsAsWhiteAsTheRoomAndNoPresetIsBrighter() {
        MaterialData white = MaterialData.DEFAULT.with(m -> {
            m.baseColor = Vector3f.ONE;
            m.roughness = 1.0f;
        });
        assertEquals(0.5, ballInRoom(white), 0.015);
        for (MaterialPreset preset : MaterialPreset.values()) {
            double brightness = ballInRoom(preset.material());
            assertTrue(brightness < 0.515, preset + " sends out more than it gets: " + brightness);
        }
    }

    @Test
    void aMattPlaneIsAsBrightAsTheLightSays() {
        MaterialData grey = MaterialData.DEFAULT.with(m -> {
            m.baseColor = new Vector3f(0.5f, 0.5f, 0.5f);
            m.roughness = 1.0f;
            m.specular = 0.0f;
        });
        for (Light.Type type : Light.Type.values()) {
            Light light = Light.defaults(type).with(d -> {
                d.intensity = 2.0f;
                d.width = 0.2f;
                d.height = 0.2f;
            });
            // Two metres above the plane, shining straight down.
            SceneSnapshot scene = scene(new Vector3f(0, 1, 0), new Vector3f(0, -1, 0), new Vector3f(0, 0, -1),
                    Vector3f.ZERO, List.of(new LightItem(light, place(0, 2, 0))),
                    List.of(item(PrimitiveMeshes.plane(4), grey, place(0, 0, 0))));
            double expected = 0.5 * 2.0 / (type == Light.Type.SUN ? 1 : 4);
            assertEquals(expected, middle(render(scene, 8), SIZE / 2, SIZE / 2), 0.03 * expected, type.name());
        }
    }

    @Test
    void aGlassBallTurnsThePictureBehindItUpsideDown() {
        // Red above the horizon, blue below.
        float[] rgb = new float[64 * 32 * 3];
        for (int i = 0; i < 64 * 32; i++) {
            rgb[i * 3 + (i < 64 * 16 ? 0 : 2)] = 1.0f;
        }
        Environment sky = Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.HDRI;
            e.hdri = new HdrImage(64, 32, rgb);
        });
        MaterialData glass = MaterialData.DEFAULT.with(m -> {
            m.baseColor = Vector3f.ONE;
            m.roughness = 0.0f;
            m.transmission = 1.0f;
        });
        CameraSnapshot camera = new CameraSnapshot(new Vector3f(0, 0, 3), new Vector3f(0, 0, -1),
                new Vector3f(0, 1, 0), 45, 0.1f, 100);
        HdrImage picture = render(new SceneSnapshot(camera, sky, List.of(),
                List.of(item(PrimitiveMeshes.sphere(0.8f), glass, place(0, 0, 0))), List.of(), null), 16);
        int above = (SIZE * 5 / 16 * SIZE + SIZE / 2) * 3;
        int below = (SIZE * 11 / 16 * SIZE + SIZE / 2) * 3;
        assertTrue(picture.rgb()[above + 2] > 3 * picture.rgb()[above], "the upper half of the ball shows blue");
        assertTrue(picture.rgb()[below] > 3 * picture.rgb()[below + 2], "the lower half shows red");
    }

    /** The brightness of the middle of a ball, in surroundings that are 0.5 bright in every direction. */
    private static double ballInRoom(MaterialData material) {
        Environment room = Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = new Vector3f(0.5f, 0.5f, 0.5f);
        });
        CameraSnapshot camera = new CameraSnapshot(new Vector3f(0, 0, 3), new Vector3f(0, 0, -1),
                new Vector3f(0, 1, 0), 30, 0.1f, 100);
        return middle(render(new SceneSnapshot(camera, room, List.of(),
                List.of(item(PrimitiveMeshes.sphere(0.8f), material, place(0, 0, 0))), List.of(), null), 64),
                SIZE / 2, SIZE / 2);
    }

    private static SceneSnapshot scene(Vector3f eye, Vector3f forward, Vector3f up, Vector3f around,
            List<LightItem> lights, List<MeshItem> meshes) {
        Environment environment = Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = around;
        });
        return new SceneSnapshot(new CameraSnapshot(eye, forward, up, 30, 0.1f, 100), environment, lights, meshes,
                List.of(), null);
    }

    private static MeshItem item(MeshData mesh, MaterialData material, float[] matrix) {
        return new MeshItem(mesh, material, matrix);
    }

    private static float[] place(float x, float y, float z) {
        float[] matrix = Matrix4f.identity();
        matrix[12] = x;
        matrix[13] = y;
        matrix[14] = z;
        return matrix;
    }

    private static HdrImage render(SceneSnapshot scene, int samples) {
        return PathTracer.render(scene, SIZE, SIZE, new TraceSettings(samples, false), part -> { }, () -> false);
    }

    /** The average of all colours of the four by four pixels around a place. */
    private static double middle(HdrImage picture, int x, int y) {
        double sum = 0;
        for (int row = y - 2; row < y + 2; row++) {
            for (int i = (row * SIZE + x - 2) * 3; i < (row * SIZE + x + 2) * 3; i++) {
                sum += picture.rgb()[i];
            }
        }
        return sum / 48;
    }
}
