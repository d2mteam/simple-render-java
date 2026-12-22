package com.simplerender.scene;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import com.simplerender.particle.EmitterPreset;
import java.util.List;
import org.junit.jupiter.api.Test;

class SceneTest {
    private static final MeshData CUBE = PrimitiveMeshes.cube(1);

    private final Scene scene = new Scene();

    @Test
    void snapshotSortsVisibleObjectsByKind() {
        scene.addAll(List.of(
                mesh("a"),
                mesh("hidden").withVisible(false),
                SceneObject.light("lamp", Transform.at(1, 2, 3), Light.defaults(Light.Type.POINT)),
                SceneObject.emitter("fire", Transform.IDENTITY, EmitterPreset.FIRE.settings())));
        scene.update(0.016f, InputState.IDLE);

        SceneSnapshot snapshot = scene.snapshot();
        assertEquals(1, snapshot.meshes().size());
        assertEquals(1, snapshot.lights().size());
        assertEquals(1, snapshot.particles().size());
        assertEquals(new Vector3f(1, 2, 3), snapshot.lights().get(0).position());
    }

    @Test
    void replaceKeepsPlaceAndOldSnapshotsStayUnchanged() {
        SceneObject a = mesh("a");
        scene.addAll(List.of(a, mesh("b")));
        SceneSnapshot before = scene.snapshot();
        scene.replace(a.withTransform(Transform.at(7, 0, 0)));

        assertEquals(List.of("a", "b"), scene.objects().stream().map(SceneObject::name).toList());
        assertEquals(7.0f, scene.snapshot().meshes().get(0).modelMatrix()[12]);
        assertEquals(0.0f, before.meshes().get(0).modelMatrix()[12]);
    }

    @Test
    void removeThenInsertRestoresTheOrder() {
        SceneObject b = mesh("b");
        scene.addAll(List.of(mesh("a"), b, mesh("c")));
        int index = scene.indexOf(b.id());
        scene.remove(b.id());
        assertTrue(scene.find(b.id()).isEmpty());
        scene.insert(index, b);
        assertEquals(List.of("a", "b", "c"), scene.objects().stream().map(SceneObject::name).toList());
    }

    @Test
    void importedPositionBecomesTheObjectsPosition() {
        float[] imported = { 2, 0, 0, 0, 0, 2, 0, 0, 0, 0, 2, 0, 10, 0, 0, 1 }; // scale 2, x + 10
        SceneObject object = SceneObject.mesh("a", CUBE, MaterialData.DEFAULT, imported);
        assertEquals(new Vector3f(10, 0, 0), object.transform().position());
        assertArrayEquals(imported, object.modelMatrix());

        // The user's scale is applied around the object's own origin, so it stays where it is.
        SceneObject scaled = object.withTransform(object.transform().withScale(new Vector3f(3, 3, 3)));
        assertEquals(6.0f, scaled.modelMatrix()[0]);
        assertEquals(10.0f, scaled.modelMatrix()[12]);
    }

    private static SceneObject mesh(String name) {
        return SceneObject.mesh(name, CUBE, MaterialData.DEFAULT, null);
    }
}
