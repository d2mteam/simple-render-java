package com.simplerender.render;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureData;
import com.simplerender.render.gl.GpuMesh;
import com.simplerender.render.gl.GpuSampler;
import com.simplerender.render.gl.GpuTexture;
import java.util.HashMap;
import java.util.Map;

/**
 * Uploads CPU assets to the GPU on first use and remembers the result.
 *
 * <p>Meshes and textures are keyed by object identity, so the same {@link MeshData} drawn many
 * times is uploaded once; they are freed after a while without being drawn (see {@link IdleCache}). Animated meshes are
 * a new object in every frame, so they are keyed by {@link MeshData#key()} and their buffer is written over.
 * Samplers are keyed by value, so all materials with the same filtering share one sampler object;
 * there are only a few of them, so they are kept.
 */
final class GpuResourceCache implements AutoCloseable {
    private static final long BUDGET_BYTES = 512L << 20;

    private final IdleCache<MeshData, GpuMesh> meshes =
            new IdleCache<>(GpuMesh::new, GpuMesh::close, GpuMesh::bytes, BUDGET_BYTES);
    private final IdleCache<Object, GpuMesh> animatedMeshes =
            new IdleCache<>(null, GpuMesh::close, GpuMesh::bytes, BUDGET_BYTES); // made from the mesh, not the key
    private final IdleCache<TextureData, GpuTexture> textures =
            new IdleCache<>(GpuTexture::new, GpuTexture::close, GpuTexture::bytes, BUDGET_BYTES);
    private final Map<SamplerData, GpuSampler> samplers = new HashMap<>();

    GpuMesh mesh(MeshData mesh) {
        if (mesh.key() == null) {
            return meshes.get(mesh);
        }
        GpuMesh gpuMesh = animatedMeshes.get(mesh.key(), key -> new GpuMesh(mesh));
        gpuMesh.update(mesh);
        return gpuMesh;
    }

    GpuTexture texture(TextureData texture) {
        return textures.get(texture);
    }

    GpuSampler sampler(SamplerData sampler) {
        return samplers.computeIfAbsent(sampler, GpuSampler::new);
    }

    /**
     * Called once at the end of every frame, on the render thread: frees what has not been drawn for a while.
     *
     * @param withMaterials whether the frame showed any; if not, the textures stay for when they are needed again
     */
    void endFrame(boolean withMaterials) {
        meshes.endFrame();
        animatedMeshes.endFrame();
        if (withMaterials) {
            textures.endFrame();
        }
    }

    @Override
    public void close() {
        meshes.close();
        animatedMeshes.close();
        textures.close();
        samplers.values().forEach(GpuSampler::close);
        samplers.clear();
    }
}
