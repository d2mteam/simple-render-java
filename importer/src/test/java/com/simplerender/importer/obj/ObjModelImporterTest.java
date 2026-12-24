package com.simplerender.importer.obj;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.importer.ModelImporter.ImportedModel;
import com.simplerender.scene.ObjectContent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ObjModelImporterTest {
    @TempDir
    Path dir;

    @Test
    void readsGroupsNgonsNegativeIndicesAndMaterials() throws Exception {
        Files.createDirectories(dir.resolve("my textures"));
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png",
                dir.resolve("my textures/wall paint.png").toFile());
        Files.writeString(dir.resolve("my materials.mtl"), """
                newmtl wall
                Kd 1 0.5 0.25
                Ns 250
                d 0.5
                map_Kd -s 2 3 my textures\\wall paint.png
                map_Bump -bm 0.5 missing.png
                newmtl plain
                Ks 0 0 0
                Pc 0.5
                anisor 0.25
                """);
        Files.writeString(dir.resolve("model.obj"), """
                mtllib my materials.mtl
                v 0 0 0
                v 1 0 0
                v 1 1 0
                v 0.5 1.5 0
                v 0 1 0
                o pentagon
                usemtl wall
                f 1 2 3 4 5
                o triangle
                usemtl plain
                f -5 -4 -3
                """);
        ImportedModel model = new ObjModelImporter().importModel(dir.resolve("model.obj"));

        assertEquals(2, model.nodes().size());
        assertEquals("pentagon", model.nodes().get(0).name());
        ObjectContent.Mesh pentagon = (ObjectContent.Mesh) model.nodes().get(0).content();
        assertEquals(9, pentagon.mesh().indices().length); // five corners make three triangles
        assertArrayEquals(new float[] { 0, 0, 1 }, Arrays.copyOf(pentagon.mesh().normals(), 3), 1e-6f);

        MaterialData wall = pentagon.material();
        assertEquals(1.0f, wall.baseColor().x());
        assertEquals(0.5f, wall.roughness(), 0.01f); // Ns 250
        assertEquals(AlphaMode.BLEND, wall.alphaMode());
        assertEquals(0.5f, wall.opacity());
        TextureSlot color = wall.texture(TextureMap.BASE_COLOR).orElseThrow();
        assertEquals(3.0f, color.uvTransform().tilingV());
        assertTrue(wall.texture(TextureMap.NORMAL).isEmpty(), "a missing image is only a warning");
        MaterialData plain = ((ObjectContent.Mesh) model.nodes().get(1).content()).material();
        assertEquals(1.0f, plain.roughness());
        assertEquals(0.5f, plain.clearcoat());
        assertEquals(90.0f, plain.anisotropicRotation());
    }

    @Test
    void cutsConcavePolygonsIntoTrianglesFacingTheSameWay() throws Exception {
        // an L that starts at (2, 1): from there a fan would cover the notch and turn a triangle over
        Files.writeString(dir.resolve("l.obj"), """
                v 0 0 0
                v 2 0 0
                v 2 1 0
                v 1 1 0
                v 1 2 0
                v 0 2 0
                f 3 4 5 6 1 2
                """);
        ImportedModel model = new ObjModelImporter().importModel(dir.resolve("l.obj"));
        MeshData mesh = ((ObjectContent.Mesh) model.nodes().get(0).content()).mesh();

        float[] p = mesh.positions();
        int[] indices = mesh.indices();
        assertEquals(12, indices.length);
        for (int i = 0; i < indices.length; i += 3) {
            int a = indices[i] * 3;
            int b = indices[i + 1] * 3;
            int c = indices[i + 2] * 3;
            float turn = (p[b] - p[a]) * (p[c + 1] - p[a + 1]) - (p[b + 1] - p[a + 1]) * (p[c] - p[a]);
            assertTrue(turn > 0, "triangle " + i / 3 + " faces +Z like the L");
        }
    }
}
