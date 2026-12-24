package com.simplerender.scene;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Binding;
import com.simplerender.animation.MeshMotion;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Transform;
import com.simplerender.particle.EmitterSettings;

/** What a {@link SceneObject} is: a mesh, a light, a particle emitter, bones, or nothing but a holder for others. */
public sealed interface ObjectContent {

    /**
     * A mesh with its material.
     *
     * @param localMatrix applied before the object's own {@link Transform} (column-major): what that cannot
     *                    express, or where the clips of an animated mesh have moved it; usually the identity
     * @param motion      how an animated mesh moves, or {@code null}; {@code mesh} and {@code localMatrix} are then
     *                    its rest pose
     * @param binding     ties the mesh to the {@link Bones} that it belongs to, or {@code null}; {@code mesh} is
     *                    then as it was before they bent it
     */
    record Mesh(MeshData mesh, MaterialData material, float[] localMatrix, MeshMotion motion, Binding binding)
            implements ObjectContent {
        public Mesh(MeshData mesh, MaterialData material, float[] localMatrix) {
            this(mesh, material, localMatrix, null, null);
        }

        /** Another mesh in the same place. No clip moves it: joints and morph targets belong to the old vertices. */
        public Mesh withMesh(MeshData mesh) {
            return new Mesh(mesh, material, localMatrix, null, binding);
        }

        public Mesh withMaterial(MaterialData material) {
            return new Mesh(mesh, material, localMatrix, motion, binding);
        }

        public Mesh withLocalMatrix(float[] localMatrix) {
            return new Mesh(mesh, material, localMatrix, motion, binding);
        }

        public Mesh withMotion(MeshMotion motion) {
            return new Mesh(mesh, material, localMatrix, motion, binding);
        }

        public Mesh withBinding(Binding binding) {
            return new Mesh(mesh, material, localMatrix, motion, binding);
        }
    }

    /** A light at the object's position, shining along the object's local -Y axis (down). */
    record Lamp(Light light) implements ObjectContent {
    }

    /** A particle source at the object's position, emitting along the object's local +Y axis (up). */
    record Emitter(EmitterSettings settings) implements ObjectContent {
    }

    /** Bones, which can be posed and then bend the meshes that belong to this object. */
    record Bones(Armature armature) implements ObjectContent {
    }

    /** Nothing to see: a place that other objects belong to, so that they move and hide together. */
    record Empty() implements ObjectContent {
    }
}
