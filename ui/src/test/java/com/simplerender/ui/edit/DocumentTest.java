package com.simplerender.ui.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
