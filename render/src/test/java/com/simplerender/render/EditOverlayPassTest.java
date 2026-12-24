package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.EditOverlay;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.ViewMapping;
import java.awt.image.BufferedImage;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EditOverlayPassTest {
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;

    /** A cube with its top selected: edges in front are drawn, those behind it are not. */
    @Test
    void onlyWhatCanBeSeenIsDrawn() {
        Scene scene = ParticlePassTest.floorAndCube();
        scene.lookAt(new Vector3f(1.6f, 1.9f, 4.4f), new Vector3f(0, 0.5f, 1.5f));
        PlacedObject cube = scene.shownObjects().getLast();
        PolygonMesh mesh = PolygonMesh.of(PrimitiveMeshes.cube(1));
        try (TestRenderer renderer = new TestRenderer(WIDTH, HEIGHT)) {
            BufferedImage plain = renderer.render(scene.snapshot(), "edit-overlay-off");
            BufferedImage edited = null;
            for (Kind kind : Kind.values()) {
                MeshSelection top = new MeshSelection(Kind.FACE, Set.of(4)).to(kind, mesh);
                scene.setEditOverlay(new EditOverlay(mesh, top, false, cube.modelMatrix()));
                edited = renderer.render(scene.snapshot(), "edit-overlay-" + kind.name().toLowerCase());
            }
            SceneSnapshot shown = scene.snapshot();
            assertNotEquals(at(plain, shown, cube, 0.5f, 0, 0.5f), at(edited, shown, cube, 0.5f, 0, 0.5f));
            assertNotEquals(at(plain, shown, cube, 0, 0.5f, -0.5f), at(edited, shown, cube, 0, 0.5f, -0.5f));
            assertEquals(at(plain, shown, cube, -0.5f, 0, -0.5f), at(edited, shown, cube, -0.5f, 0, -0.5f));
            assertEquals(at(plain, shown, cube, 0, -0.5f, -0.5f), at(edited, shown, cube, 0, -0.5f, -0.5f));
        }
    }

    /** The colour at a place given in the space of the object. */
    private static int at(BufferedImage image, SceneSnapshot scene, PlacedObject object, float x, float y, float z) {
        ViewMapping.Point pixel = new ViewMapping(scene.camera(), WIDTH, HEIGHT)
                .project(Matrix4f.transformPoint(object.modelMatrix(), new Vector3f(x, y, z))).orElseThrow();
        return image.getRGB((int) pixel.x(), (int) pixel.y());
    }
}
