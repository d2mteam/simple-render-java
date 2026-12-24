package com.simplerender.importer.gltf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.simplerender.importer.ModelImporter.ImportedPrimitive;
import com.simplerender.importer.ModelImporters;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GltfAnimationTest {
    @TempDir
    Path dir;

    /**
     * A skinned triangle whose one joint (node 1, at y = 1) rises to y = 3 in the second second, and a second
     * triangle that nothing moves.
     *
     * @param keyCount of the translation channel; 2 are stored
     */
    private Path file(int keyCount) throws Exception {
        ByteBuffer bin = ByteBuffer.allocate(36 + 12 + 48 + 64 + 8 + 24).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 }) bin.putFloat(f); // 0: positions
        for (int v = 0; v < 3; v++) bin.put(new byte[4]); // 36: joints
        for (int v = 0; v < 3; v++) for (float f : new float[] { 2, 0, 0, 0 }) bin.putFloat(f); // 48: weights
        for (int i = 0; i < 16; i++) bin.putFloat(i % 5 == 0 ? 1 : i == 13 ? -1 : 0); // 96: inverse bind matrix
        bin.putFloat(1).putFloat(2); // 160: key times
        for (float f : new float[] { 0, 1, 0, 0, 3, 0 }) bin.putFloat(f); // 168: translations
        String json = """
                {"asset":{"version":"2.0"},"scenes":[{"nodes":[0,1,2]}],
                 "nodes":[{"mesh":0,"skin":0,"translation":[7,0,0]},{"translation":[0,1,0]},{"mesh":1}],
                 "skins":[{"joints":[1],"inverseBindMatrices":3}],
                 "meshes":[{"primitives":[{"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2}}]},
                           {"primitives":[{"attributes":{"POSITION":0}}]}],
                 "animations":[{"name":"rise","channels":[{"sampler":0,"target":{"node":1,"path":"translation"}}],
                                "samplers":[{"input":4,"output":5}]}],
                 "buffers":[{"byteLength":192,"uri":"data:application/octet-stream;base64,%s"}],
                 "bufferViews":[{"buffer":0,"byteLength":192}],
                 "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},
                              {"bufferView":0,"byteOffset":36,"componentType":5121,"count":3,"type":"VEC4"},
                              {"bufferView":0,"byteOffset":48,"componentType":5126,"count":3,"type":"VEC4"},
                              {"bufferView":0,"byteOffset":96,"componentType":5126,"count":1,"type":"MAT4"},
                              {"bufferView":0,"byteOffset":160,"componentType":5126,"count":%d,"type":"SCALAR"},
                              {"bufferView":0,"byteOffset":168,"componentType":5126,"count":2,"type":"VEC3"}]}
                """.formatted(Base64.getEncoder().encodeToString(bin.array()), keyCount);
        return Files.writeString(dir.resolve("skin.gltf"), json);
    }

    @Test
    void readsSkinAndClipOnlyForWhatMoves() throws Exception {
        List<SceneObject> objects = new ModelImporters().load(file(2));
        ObjectContent.Mesh skinned = (ObjectContent.Mesh) objects.get(0).content();

        assertNull(((ObjectContent.Mesh) objects.get(1).content()).motion());
        assertEquals("rise", skinned.motion().rig().clips().get(0).name());
        // At rest the joint undoes its inverse bind matrix, and the node of a skinned mesh does not count.
        assertArrayEquals(new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 }, skinned.mesh().positions(), 1e-6f);
        ObjectContent.Mesh later = (ObjectContent.Mesh) objects.get(0).shownAt(1.5).content();
        assertArrayEquals(new float[] { 0, 1, 0, 1, 1, 0, 0, 2, 0 }, later.mesh().positions(), 1e-6f);
    }

    @Test
    void opensWithoutADamagedAnimation() throws Exception {
        ImportedPrimitive skinned = new GltfModelImporter().importModel(file(3)).primitives().get(0);
        assertNotNull(skinned.meshData());
        assertNull(skinned.motion());
        assertEquals(0, skinned.transform()[12]); // its joint still places it, not its node
    }
}
