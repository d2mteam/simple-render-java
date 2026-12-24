package com.simplerender.importer.gltf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.simplerender.animation.Channel;
import com.simplerender.animation.Clip;
import com.simplerender.animation.Deformer;
import com.simplerender.animation.MeshMotion;
import com.simplerender.animation.MorphTarget;
import com.simplerender.animation.Rig;
import com.simplerender.animation.Skin;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.importer.ModelImporters;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.Transform;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnimationSavingTest {
    private static final double[] TIMES = { 0, 0.3, 1, 1.7 };
    private static final float[] NONE = { 0, 0, 0 };
    private static final float[] ONE = { 1, 1, 1 };
    private static final float[] NO_TURN = { 0, 0, 0, 1 };

    @TempDir
    Path dir;

    @Test
    void aProjectKeepsModelsTheirClipsAndTheirCopies() throws Exception {
        List<SceneObject> bar = skinnedModel();
        SceneObject morphing = morphingModel();
        // A second copy of the first model, which plays its other clip, and one part that was moved away.
        SceneObject copy = playing(bar.get(0), 1, MeshMotion.newCopy()).duplicate("Copy");
        SceneObject moved = bar.get(1).withTransform(bar.get(1).transform()
                .withPosition(new Vector3f(5, 0, 0)).withRotation(new Vector3f(0, 90, 0)));
        List<SceneObject> objects = List.of(bar.get(0), moved, morphing, copy.withVisible(false));

        Path file = dir.resolve("animated.srp");
        ProjectFile.save(new Project(objects, Environment.DEFAULT, new Camera().pose(), new PostProcessSettings()),
                file);
        List<SceneObject> opened = ProjectFile.load(file).objects();

        for (int i = 0; i < objects.size(); i++) {
            MeshMotion before = objects.get(i).motion();
            MeshMotion after = opened.get(i).motion();
            assertEquals(before.clip(), after.clip());
            assertEquals(before.rig().clips().stream().map(Clip::name).toList(),
                    after.rig().clips().stream().map(Clip::name).toList());
            assertEquals(objects.get(i).transform(), opened.get(i).transform());
            for (double time : TIMES) {
                assertArrayEquals(world(objects.get(i), time), world(opened.get(i), time), 1e-5f);
            }
        }
        assertEquals(opened.get(0).motion().copy(), opened.get(1).motion().copy());
        assertNotEquals(opened.get(0).motion().copy(), opened.get(3).motion().copy());
    }

    @Test
    void anExportedModelMovesAsBefore() throws Exception {
        SceneObject holder = SceneObject.empty("holder", new Transform(new Vector3f(1, 2, 3), new Vector3f(0, 40, 0),
                new Vector3f(2, 2, 2)));
        List<SceneObject> objects = new ArrayList<>(skinnedModel());
        objects.replaceAll(object -> object.withParent(holder.id()));
        objects.add(morphingModel());
        objects.add(holder);
        Path file = dir.resolve("animated.glb");
        GltfModelExporter.export(objects, file);
        List<SceneObject> opened = new ModelImporters().load(file);

        assertEquals(objects.size(), opened.size());
        for (SceneObject before : objects.subList(0, 3)) {
            SceneObject after = opened.stream().filter(o -> o.name().equals(before.name())).findAny().orElseThrow();
            assertEquals(before.motion().clip(), after.motion().clip());
            assertEquals(before.motion().rig().clips().stream().map(Clip::name).toList(),
                    after.motion().rig().clips().stream().map(Clip::name).toList());
            for (double time : TIMES) {
                assertArrayEquals(world(new SceneTree(objects).place(before), time),
                        world(new SceneTree(opened).place(after), time), 1e-5f);
            }
        }
    }

    @Test
    void convertingToAMeshLeavesTheVerticesWhereTheyAre() {
        List<SceneObject> objects = new ArrayList<>(skinnedModel());
        objects.add(morphingModel());
        for (SceneObject object : objects) {
            SceneObject still = object.stillAt(0.7);
            assertNull(still.motion());
            assertArrayEquals(world(object, 0.7), world(still, 0), 1e-5f);
        }
    }

    /** Two triangles of one model: one bent by a second joint, one that follows a turning node. */
    private static List<SceneObject> skinnedModel() {
        float h = (float) Math.sqrt(0.5);
        Channel bend = new Channel(1, Channel.Path.ROTATION, Channel.Interpolation.LINEAR, new float[] { 0, 2 },
                new float[] { 0, 0, 0, 1, 0, 0, h, h });
        Channel rise = new Channel(0, Channel.Path.TRANSLATION, Channel.Interpolation.CUBICSPLINE,
                new float[] { 0, 2 },
                new float[] { 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0 });
        Rig rig = new Rig(List.of(
                new Rig.Node("root", -1, new float[] { 0, 1, 0 }, NO_TURN, ONE, null, new float[0]),
                new Rig.Node("elbow", 0, new float[] { 1, 0, 0 }, NO_TURN, ONE, null, new float[0])),
                List.of(new Clip("bend", List.of(bend)), new Clip("rise", List.of(rise))));
        float[] bind = Matrix4f.identity();
        bind[12] = -1;
        bind[13] = -1;
        float[] start = Matrix4f.identity();
        start[13] = -1;
        Skin skin = new Skin(new int[] { 0, 1 }, new float[][] { start, bind },
                new int[] { 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0 },
                new float[] { 0.25f, 0.75f, 0, 0, 0.5f, 0.5f, 0, 0, 1, 0, 0, 0 });
        long copy = MeshMotion.newCopy();
        return List.of(
                object("Bent", triangle(1), rig, 0, skin, List.of(), Matrix4f.identity(), copy),
                object("Turned", triangle(2), rig, 1, null, List.of(), rig.pose(-1, 0).matrices()[1], copy));
    }

    private static SceneObject morphingModel() {
        Channel grow = new Channel(0, Channel.Path.WEIGHTS, Channel.Interpolation.LINEAR, new float[] { 0, 2 },
                new float[] { 0, 1 });
        Rig rig = new Rig(List.of(
                new Rig.Node("face", -1, new float[] { -3, 0, 0 }, NO_TURN, ONE, null, new float[] { 0.25f })),
                List.of(new Clip("grow", List.of(grow))));
        MorphTarget target = new MorphTarget(new float[] { 0, 0, 0, 2, 0, 0, 0, 2, 0 }, null, null);
        return object("Morphing", triangle(1), rig, 0, null, List.of(target), rig.pose(-1, 0).matrices()[0],
                MeshMotion.newCopy());
    }

    private static MeshData triangle(float size) {
        return new MeshData(new float[] { 0, 0, 0, size, 0, 0, 0, size, 0 },
                new float[] { 0, 0, 1, 0, 0, 1, 0, 0, 1 }, new float[] { 0, 0, 1, 0, 0, 1 }, new int[] { 0, 1, 2 });
    }

    private static SceneObject object(String name, MeshData base, Rig rig, int node, Skin skin,
            List<MorphTarget> targets, float[] matrix, long copy) {
        MeshData rest = skin == null && targets.isEmpty() ? base
                : Deformer.deform(base, targets, skin, rig.pose(-1, 0), node, null);
        return SceneObject.animated(name, rest, MaterialData.DEFAULT, matrix,
                new MeshMotion(rig, node, base, skin, targets, 0, Vector3f.ZERO, copy));
    }

    private static SceneObject playing(SceneObject object, int clip, long copy) {
        ObjectContent.Mesh mesh = (ObjectContent.Mesh) object.content();
        return object.withContent(new ObjectContent.Mesh(mesh.mesh(), mesh.material(), mesh.localMatrix(),
                mesh.motion().withClip(clip).withCopy(copy)));
    }

    /** Where the vertices are in the world at a time. */
    private static float[] world(SceneObject object, double time) {
        return world(new SceneTree(List.of(object)).place(object), time);
    }

    private static float[] world(PlacedObject object, double time) {
        PlacedObject shown = object.shownAt(time);
        float[] positions = ((ObjectContent.Mesh) shown.content()).mesh().positions();
        float[] matrix = shown.modelMatrix();
        for (int i = 0; i < positions.length; i += 3) {
            Vector3f p = Matrix4f.transformPoint(matrix,
                    new Vector3f(positions[i], positions[i + 1], positions[i + 2]));
            positions[i] = p.x();
            positions[i + 1] = p.y();
            positions[i + 2] = p.z();
        }
        return positions;
    }
}
