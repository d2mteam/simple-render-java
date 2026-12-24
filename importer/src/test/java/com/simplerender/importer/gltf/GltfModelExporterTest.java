package com.simplerender.importer.gltf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.ModifiedMesh;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.spline.PrimitiveSplines;
import com.simplerender.importer.ModelImporters;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.Transform;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GltfModelExporterTest {
    @TempDir
    Path dir;

    /** Stretched after it was turned, and not standing on the floor. */
    private static final Transform PLACE = new Transform(new Vector3f(1, 5, -2), new Vector3f(20, 30, 40),
            new Vector3f(1, 2, 3));

    @Test
    void whatWasSavedOpensAsItWas() throws Exception {
        MaterialData denim = MaterialPreset.DENIM.material();
        MaterialData withNodes = denim.with(m -> m.nodes = MaterialNodes.fromMaterial(denim));
        float[] slanted = Transform.IDENTITY.withRotation(new Vector3f(0, 0, 45)).matrix();
        slanted = Matrix4f.multiply(PLACE.matrix(), slanted); // turned before it is stretched
        ModifiedMesh smooth = ModifiedMesh.of(PolygonMesh.of(PrimitiveMeshes.cube(1))).withMirror(1, true)
                .withSubdivision(2);
        SceneObject vase = SceneObject.mesh("Bình", PrimitiveSplines.vase().toMeshData(), denim, null)
                .withTransform(PLACE);
        List<SceneObject> saved = List.of(vase,
                SceneObject.mesh("Cube", PrimitiveMeshes.cube(1), withNodes, slanted),
                SceneObject.mesh("Smooth", smooth.toMeshData(), MaterialData.DEFAULT, null).withParent(vase.id()));
        Path file = dir.resolve("saved.glb");
        GltfModelExporter.export(saved, file);
        List<SceneObject> opened = new ArrayList<>(new ModelImporters().load(file));

        assertEquals(3, opened.size());
        opened.add(opened.remove(1)); // what belongs to the vase comes right after it
        assertEquals(opened.get(0).id(), opened.get(2).parent());
        ModifiedMesh again = (ModifiedMesh) mesh(opened.get(2)).shape();
        assertEquals(List.of(false, true, false, 2),
                List.of(again.mirrorX(), again.mirrorY(), again.mirrorZ(), again.subdivision()));
        assertEquals(smooth.base().vertices(), again.base().vertices());
        for (int i = 0; i < 3; i++) {
            assertEquals(saved.get(i).name(), opened.get(i).name());
            assertArrayEquals(new SceneTree(saved).place(saved.get(i)).modelMatrix(),
                    new SceneTree(opened).place(opened.get(i)).modelMatrix(), 1e-5f);
            assertArrayEquals(mesh(saved.get(i)).positions(), mesh(opened.get(i)).positions());
            assertArrayEquals(mesh(saved.get(i)).bitangents(), mesh(opened.get(i)).bitangents(), 1e-4f);
        }
        assertEquals(mesh(saved.get(0)).shape(), mesh(opened.get(0)).shape());
        PolygonMesh cube = (PolygonMesh) mesh(opened.get(1)).shape();
        assertEquals(PolygonMesh.of(mesh(saved.get(1))).vertices(), cube.vertices());
        for (int f = 0; f < 6; f++) {
            Face face = PolygonMesh.of(mesh(saved.get(1))).faces().get(f);
            assertArrayEquals(face.vertices(), cube.faces().get(f).vertices());
            assertArrayEquals(face.uvs(), cube.faces().get(f).uvs());
            assertArrayEquals(face.sharp(), cube.faces().get(f).sharp());
        }

        MaterialData plain = material(opened.get(0));
        assertEquals(denim.with(m -> m.textures.clear()), plain.with(m -> m.textures.clear()));
        assertEquals(denim.textures().keySet(), plain.textures().keySet());
        for (TextureMap map : denim.textures().keySet()) {
            assertEquals(denim.textures().get(map).generator(), plain.textures().get(map).generator());
            assertArrayEquals(denim.textures().get(map).texture().rgba(), plain.textures().get(map).texture().rgba());
        }
        assertEquals(withNodes.nodes().links(), material(opened.get(1)).nodes().links());
        assertEquals(withNodes.nodes().nodes().size(), material(opened.get(1)).nodes().nodes().size());
    }

    @Test
    void changesOfOtherProgramsWin() throws Exception {
        MaterialData material = MaterialPreset.BRUSHED_STEEL.material().with(m -> m.subsurface = 0.5f);
        Path file = dir.resolve("changed.glb");
        GltfModelExporter.export(List.of(SceneObject.mesh("Vase", PrimitiveSplines.vase().toMeshData(), material,
                null)), file);
        // The same length, so that the file stays valid. The first "metallicFactor" is the one of glTF.
        byte[] bytes = Files.readAllBytes(file);
        String text = new String(bytes, StandardCharsets.ISO_8859_1).replaceFirst("\"metallicFactor\":1.0",
                "\"metallicFactor\":0.5");
        byte[] changed = text.getBytes(StandardCharsets.ISO_8859_1);
        int firstNumber = text.indexOf("BIN\0") + 4;
        changed[firstNumber] ^= 1; // moves the first vertex a little
        Files.write(file, changed);

        SceneObject opened = new ModelImporters().load(file).getFirst();
        assertNull(mesh(opened).shape());
        MaterialData standard = material(opened);
        assertEquals(0.5f, standard.metallic());
        assertEquals(0.0f, standard.subsurface(), "glTF has no such value");
        assertEquals(material.roughness(), standard.roughness(), 1e-3f);
        assertEquals(material.anisotropic(), standard.anisotropic(), 1e-3f);
        assertEquals(material.anisotropicRotation(), standard.anisotropicRotation(), 1e-3f);
    }

    @Test
    void transmissionAndIorAreStandardGltf() throws Exception {
        Path file = dir.resolve("water.glb");
        MaterialData water = MaterialPreset.WATER.material().with(m -> m.transmission = 0.75f);
        GltfModelExporter.export(List.of(SceneObject.mesh("Water", PrimitiveSplines.vase().toMeshData(), water,
                null)), file);
        // Without the extras, only what glTF itself holds is read.
        String text = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)
                .replace("\"simpleRender\"", "\"otherProgram\"");
        Files.write(file, text.getBytes(StandardCharsets.ISO_8859_1));

        MaterialData opened = material(new ModelImporters().load(file).getFirst());
        assertEquals(0.75f, opened.transmission());
        assertEquals(water.ior(), opened.ior(), 1e-6f);
        assertEquals(water.specular(), opened.specular(), 1e-3f);
    }

    private static MeshData mesh(SceneObject object) {
        return ((ObjectContent.Mesh) object.content()).mesh();
    }

    private static MaterialData material(SceneObject object) {
        return ((ObjectContent.Mesh) object.content()).material();
    }
}
