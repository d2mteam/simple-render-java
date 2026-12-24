package com.simplerender.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Transform;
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

    private static SceneObject mesh(String name) {
        return SceneObject.mesh(name, CUBE, MaterialData.DEFAULT, null);
    }
}
