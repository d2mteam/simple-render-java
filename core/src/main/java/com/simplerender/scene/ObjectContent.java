package com.simplerender.scene;

import com.simplerender.animation.MeshMotion;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.particle.EmitterSettings;

/** What a {@link SceneObject} is: a mesh, a light or a particle emitter. */
public sealed interface ObjectContent {

    /**
     * A mesh with its material.
     *
     * @param localMatrix rotation and scale that came with the model file, applied before the
     *                    object's own {@link Transform} (column-major)
     * @param motion      how an animated mesh moves, or {@code null}; {@code mesh} and {@code localMatrix} are then
     *                    its rest pose
     */
    record Mesh(MeshData mesh, MaterialData material, float[] localMatrix, MeshMotion motion)
            implements ObjectContent {
        public Mesh(MeshData mesh, MaterialData material, float[] localMatrix) {
            this(mesh, material, localMatrix, null);
        }

        /** Another mesh in the same place. It does not move: joints and morph targets belong to the old vertices. */
        public Mesh withMesh(MeshData mesh) {
            return new Mesh(mesh, material, localMatrix);
        }

        public Mesh withMaterial(MaterialData material) {
            return new Mesh(mesh, material, localMatrix, motion);
        }
    }

    /** A light at the object's position, shining along the object's local -Y axis (down). */
    record Lamp(Light light) implements ObjectContent {
    }

    /** A particle source at the object's position, emitting along the object's local +Y axis (up). */
    record Emitter(EmitterSettings settings) implements ObjectContent {
    }
}
