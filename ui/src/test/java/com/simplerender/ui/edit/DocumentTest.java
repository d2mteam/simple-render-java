package com.simplerender.ui.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentTest {
    @Test
    void manyChangesBetweenTwoCommitsAreOneUndoStep() {
        Document document = new Document(new Scene());
        SceneObject cube = SceneObject.mesh("Cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null);
        document.add(List.of(cube));
        document.commit("Add");

        for (int i = 1; i <= 10; i++) { // a drag
            document.change(cube.withTransform(Transform.at(i, 0, 0)));
        }
        document.commit("Move");
        assertEquals(10.0f, document.find(cube.id()).orElseThrow().transform().position().x());

        document.undo();
        assertEquals(Vector3f.ZERO, document.find(cube.id()).orElseThrow().transform().position());
        document.redo();
        assertEquals(10.0f, document.find(cube.id()).orElseThrow().transform().position().x());
        document.undo();
        document.undo(); // takes the cube away again
        assertEquals(0, document.objects().size());
    }

    @Test
    void knowsWhetherThereAreUnsavedChanges() {
        Document document = new Document(new Scene());
        SceneObject cube = SceneObject.mesh("Cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null);
        assertFalse(document.isModified());
        document.add(List.of(cube));
        assertTrue(document.isModified()); // already before the step is complete
        document.commit("Add");
        document.undo();
        assertFalse(document.isModified());
        document.redo();
        document.markSaved(document.state());
        document.undo();
        assertTrue(document.isModified());
        document.redo();
        assertFalse(document.isModified());

        // The saved state was on the redo side, which a new edit drops.
        document.undo();
        move(document, cube.withTransform(Transform.at(1, 0, 0)), cube);
        assertTrue(document.isModified());

        // Saved at the very beginning, which is forgotten after many steps.
        Document other = new Document(new Scene());
        other.add(List.of(cube));
        other.commit("Add");
        other.markSaved(other.state());
        for (int i = 1; i <= 150; i++) {
            move(other, cube.withTransform(Transform.at(i, 0, 0)), cube);
        }
        while (other.undo().isPresent()) {
            assertTrue(other.isModified());
        }
    }

    private static void move(Document document, SceneObject moved, SceneObject original) {
        if (document.find(original.id()).isEmpty()) {
            document.add(List.of(original));
        }
        document.change(moved);
        document.commit("Move");
    }
}
