package com.simplerender.importer.gltf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.simplerender.asset.HdrImage;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.spline.PrimitiveSplines;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.particle.EmitterPreset;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Light;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectFileTest {
    @TempDir
    Path dir;

    @Test
    void whatWasSavedOpensAsItWas() throws Exception {
        MeshData vase = PrimitiveSplines.vase().toMeshData();
        MaterialData denim = MaterialPreset.DENIM.material();
        Transform turned = new Transform(new Vector3f(1, 5, -2), new Vector3f(20, 370, 40), new Vector3f(1, 2, 3));
        float[] slanted = Matrix4f.multiply(turned.matrix(),
                Transform.IDENTITY.withRotation(new Vector3f(0, 0, 45)).matrix()); // no transform can do this
        // Wide enough for runs, with values from very dark to very bright.
        float[] pixels = new float[64 * 4 * 3];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = i < 300 ? 0.5f : (float) Math.pow(1.37, i % 97 - 40);
        }
        HdrImage hdri = HdrImage.read(new ByteArrayInputStream(new HdrImage(64, 4, pixels).toRadiance()));
        Environment environment = Environment.DEFAULT.with(d -> {
            d.kind = Environment.Kind.HDRI;
            d.rotationDegrees = 33;
            d.hdri = hdri;
        });
        Camera camera = new Camera();
        camera.lookAt(new Vector3f(3, 2, 1), new Vector3f(0, 1, 0));
        camera.setMoveSpeed(7);
        PostProcessSettings post = new PostProcessSettings();
        post.toneMapper = PostProcessSettings.ToneMapper.AGX;
        post.exposure = 1.7f;
        post.depthOfField = true;
        SceneObject group = SceneObject.empty("Group", turned);
        List<SceneObject> objects = List.of(
                SceneObject.mesh("Bình", vase, denim, slanted).withParent(group.id()),
                SceneObject.mesh("Copy", vase, denim, null).withVisible(false),
                group,
                SceneObject.mesh("Cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null),
                SceneObject.light("Spot", turned, Light.defaults(Light.Type.SPOT).with(d -> d.intensity = 3)),
                SceneObject.emitter("Snow", Transform.at(0, 3, 0), EmitterPreset.SNOW.settings()));

        Path file = dir.resolve("saved.srp");
        ProjectFile.save(new Project(objects, environment, camera.pose(), post), file);
        Project opened = ProjectFile.load(file);

        assertEquals(objects.size(), opened.objects().size());
        for (int i = 0; i < objects.size(); i++) {
            SceneObject before = objects.get(i);
            SceneObject after = opened.objects().get(i);
            assertEquals(before.name(), after.name());
            assertEquals(before.visible(), after.visible());
            assertEquals(before.transform(), after.transform());
            assertEquals(before.parent() == SceneObject.NO_PARENT ? SceneObject.NO_PARENT
                    : opened.objects().get(2).id(), after.parent());
            if (before.content() instanceof ObjectContent.Mesh mesh) {
                ObjectContent.Mesh loaded = (ObjectContent.Mesh) after.content();
                assertArrayEquals(mesh.localMatrix(), loaded.localMatrix());
                assertArrayEquals(mesh.mesh().positions(), loaded.mesh().positions());
                assertArrayEquals(mesh.mesh().indices(), loaded.mesh().indices());
                assertEquals(mesh.material().baseColor(), loaded.material().baseColor());
            } else {
                assertEquals(before.content(), after.content());
            }
        }
        ObjectContent.Mesh first = (ObjectContent.Mesh) opened.objects().get(0).content();
        ObjectContent.Mesh copy = (ObjectContent.Mesh) opened.objects().get(1).content();
        assertSame(first.mesh(), copy.mesh());
        assertSame(first.material(), copy.material());
        assertEquals(vase.shape(), first.mesh().shape());
        assertArrayEquals(hdri.rgb(), opened.environment().hdri().rgb());
        assertEquals(environment.with(d -> d.hdri = null), opened.environment().with(d -> d.hdri = null));
        assertEquals(camera.pose(), opened.camera());
        assertEquals(post.toneMapper, opened.postProcess().toneMapper);
        assertEquals(post.exposure, opened.postProcess().exposure);
        assertEquals(post.depthOfField, opened.postProcess().depthOfField);
    }
}
