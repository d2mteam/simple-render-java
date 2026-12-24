package com.simplerender.importer.gltf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Binding;
import com.simplerender.animation.PrimitiveArmatures;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.importer.ModelImporter.ImportedNode;
import com.simplerender.importer.ModelImporters;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BonesSavingTest {
    private static final Armature POSED = posed(PrimitiveArmatures.human());

    private final List<SceneObject> objects = figure();

    @TempDir
    Path dir;

    @Test
    void bonesAndWhatFollowsThemAreSaved() throws Exception {
        Path file = dir.resolve("figure.srp");
        ProjectFile.save(new Project(objects, Environment.DEFAULT, new Camera().pose(), new PostProcessSettings()),
                file);
        List<SceneObject> project = ProjectFile.load(file).objects();
        file = dir.resolve("figure.glb");
        GltfModelExporter.export(objects, file);
        List<SceneObject> model = new ModelImporters().load(file);

        for (List<SceneObject> opened : List.of(project, model)) {
            assertEquals(POSED, ((ObjectContent.Bones) named(opened, "Bones").content()).armature());
            assertEquals(Binding.ALL_BONES, named(opened, "Body").binding().bone());
            assertEquals(3, named(opened, "Hat").binding().bone());
            for (String name : List.of("Body", "Hat")) {
                assertArrayEquals(world(objects, name), world(opened, name), 1e-5f);
            }
        }
    }

    /** They only know the joints and skins of the file, not what this editor has added for itself. */
    @Test
    void otherProgramsSeeTheSamePose() throws Exception {
        Path model = dir.resolve("figure.glb");
        GltfModelExporter.export(objects, model);
        String bytes = new String(Files.readAllBytes(model), StandardCharsets.ISO_8859_1);
        Files.write(model, bytes.replace(GltfModelExporter.GENERATOR, "Another tool!")
                .getBytes(StandardCharsets.ISO_8859_1));

        int meshes = 0;
        for (ImportedNode node : new GltfModelImporter().importModel(model).nodes()) {
            if (node.content() instanceof ObjectContent.Mesh mesh) {
                meshes++;
                assertNull(mesh.binding());
                assertArrayEquals(world(objects, node.name()), mesh.mesh().positions(), 1e-4f); // placed by its joints
            }
        }
        assertEquals(2, meshes);
    }

    /** A sphere that all bones bend and a cube on the head, in an armature that is turned and larger. */
    private static List<SceneObject> figure() {
        SceneObject bones = SceneObject.create("Bones", new Transform(new Vector3f(1, 2, 3),
                new Vector3f(10, 80, 0), new Vector3f(2, 2, 2)), new ObjectContent.Bones(POSED));
        SceneObject body = SceneObject.mesh("Body", PrimitiveMeshes.sphere(0.5f), MaterialData.DEFAULT, null)
                .withTransform(new Transform(new Vector3f(0, 1.2f, 0), new Vector3f(0, 30, 0),
                        new Vector3f(1, 1.5f, 1))).withParent(bones.id());
        SceneObject hat = SceneObject.mesh("Hat", PrimitiveMeshes.cube(0.2f), MaterialData.DEFAULT, null)
                .withTransform(Transform.at(0, 1.7f, 0)).withParent(bones.id());
        SceneTree tree = new SceneTree(List.of(bones, body, hat));
        return List.of(bones, tree.bound(body, Binding.ALL_BONES), tree.bound(hat, 3));
    }

    private static Armature posed(Armature armature) {
        return armature
                .with(armature.bones().get(1).withPose(Transform.IDENTITY.withRotation(new Vector3f(30, 0, 10))))
                .with(armature.bones().get(3).withPose(new Transform(new Vector3f(0, 0.1f, 0),
                        new Vector3f(0, 50, 0), new Vector3f(1, 2, 1))));
    }

    /** Where the vertices of an object are in the world, as its bones have bent it. */
    private static float[] world(List<SceneObject> objects, String name) {
        PlacedObject shown = new SceneTree(objects).place(named(objects, name)).shownAt(0);
        float[] positions = ((ObjectContent.Mesh) shown.content()).mesh().positions();
        for (int i = 0; i < positions.length; i += 3) {
            Vector3f p = Matrix4f.transformPoint(shown.modelMatrix(),
                    new Vector3f(positions[i], positions[i + 1], positions[i + 2]));
            positions[i] = p.x();
            positions[i + 1] = p.y();
            positions[i + 2] = p.z();
        }
        return positions;
    }

    private static SceneObject named(List<SceneObject> objects, String name) {
        return objects.stream().filter(object -> object.name().equals(name)).findFirst().orElseThrow();
    }
}
