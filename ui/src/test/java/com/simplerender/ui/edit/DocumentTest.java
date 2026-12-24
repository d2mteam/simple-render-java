package com.simplerender.ui.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.animation.PrimitiveArmatures;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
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

    @Test
    void branchesAreCopiedAndDeletedAsAWhole() {
        Document document = new Document(new Scene());
        SceneObject group = SceneObject.empty("Group", Transform.at(1, 0, 0));
        SceneObject cube = SceneObject.mesh("Cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null)
                .withParent(group.id());
        document.add(List.of(group, cube));
        document.commit("Add");
        assertEquals(List.of(group), document.selection()); // the top stands for all of it

        document.duplicateSelection();
        document.commit("Duplicate");
        SceneObject copy = document.active().orElseThrow();
        assertEquals(4, document.objects().size());
        assertEquals(List.of("Cube 2"), document.tree().children(copy.id()).stream().map(SceneObject::name).toList());

        assertEquals(2, document.deleteSelection());
        document.commit("Delete");
        assertEquals(List.of(group, cube), document.objects());
        document.undo();
        assertEquals(1, document.tree().children(copy.id()).size());
    }

    @Test
    void anObjectStaysWhereItIsWhenItGetsAnotherParent() {
        Document document = new Document(new Scene());
        SceneObject group = SceneObject.empty("Group", Transform.at(1, 2, 3));
        SceneObject other = SceneObject.empty("Child", Transform.at(5, 5, 5));
        document.add(List.of(group, other));
        document.setParent(List.of(other), group.id());
        SceneObject child = document.find(other.id()).orElseThrow();
        assertEquals(new Vector3f(4, 3, 2), child.transform().position());
        assertEquals(new Vector3f(5, 5, 5), document.tree().place(child).position());

        document.setParent(List.of(group), other.id()); // it belongs to the group itself
        assertEquals(group, document.find(group.id()).orElseThrow());
    }

    @Test
    void aMeshFollowsBonesAsLongAsItBelongsToThem() {
        Document document = new Document(new Scene());
        SceneObject bones = SceneObject.create("Armature", Transform.IDENTITY,
                new ObjectContent.Bones(PrimitiveArmatures.human()));
        SceneObject group = SceneObject.empty("Group", Transform.at(1, 0, 0));
        SceneObject cube = SceneObject.mesh("Cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null)
                .withParent(group.id());
        document.add(List.of(bones, group, cube));
        document.commit("Add");

        document.setParent(List.of(group), bones.id()); // the cube comes along
        SceneObject bound = document.find(cube.id()).orElseThrow();
        assertNotNull(bound.binding());

        document.setParent(List.of(bound), bones.id()); // still the same bones
        document.commit("Set parent");
        SceneObject moved = document.find(cube.id()).orElseThrow();
        assertSame(bound.binding(), moved.binding());

        document.setParent(List.of(moved), SceneObject.NO_PARENT);
        document.commit("Clear parent");
        assertNull(document.find(cube.id()).orElseThrow().binding());
        document.undo();
        assertSame(bound.binding(), document.find(cube.id()).orElseThrow().binding());
    }

    private static void move(Document document, SceneObject moved, SceneObject original) {
        if (document.find(original.id()).isEmpty()) {
            document.add(List.of(original));
        }
        document.change(moved);
        document.commit("Move");
    }
}
