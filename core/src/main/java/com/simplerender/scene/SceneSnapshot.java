package com.simplerender.scene;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Vector3f;
import com.simplerender.particle.ParticleBatch;
import java.util.List;

/**
 * Everything the renderer needs for one frame, copied out of the {@link Scene}.
 *
 * <p>The renderer only ever sees snapshots, never the live scene, so the UI can keep
 * editing the scene while a frame is being drawn. Hidden objects are left out.
 *
 * @param editOverlay {@code null} unless a mesh is being edited
 */
public record SceneSnapshot(
        CameraSnapshot camera,
        Environment environment,
        List<LightItem> lights,
        List<MeshItem> meshes,
        List<ParticleBatch> particles,
        EditOverlay editOverlay) {

    /** A mesh + material to draw with a fixed model matrix (column-major). */
    public record MeshItem(MeshData mesh, MaterialData material, float[] modelMatrix) {
    }

    /** A light with its place in the world. */
    public record LightItem(Light light, float[] modelMatrix) {
        public Vector3f position() {
            return new Vector3f(modelMatrix[12], modelMatrix[13], modelMatrix[14]);
        }

        /** Unit vector the light shines along (the object's local -Y axis). */
        public Vector3f direction() {
            return new Vector3f(-modelMatrix[4], -modelMatrix[5], -modelMatrix[6]).normalize();
        }
    }

    /** The scene as it belongs in an exported picture. */
    public SceneSnapshot withoutEditOverlay() {
        return new SceneSnapshot(camera, environment, lights, meshes, particles, null);
    }
}
