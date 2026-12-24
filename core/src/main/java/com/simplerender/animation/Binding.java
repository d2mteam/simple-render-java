package com.simplerender.animation;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.Arrays;
import java.util.List;

/**
 * Ties a mesh to the bones of an {@link Armature}, which bend it from then on, or to one of them. How much each bone
 * moves each vertex is found out when it is needed, and again when the shape of the mesh or of the armature has
 * changed. Immutable, apart from remembering that and the latest bent mesh.
 *
 * <p>The object is compared by identity: the bent meshes carry it as their key, so every mesh in the scene needs its
 * own, see {@link #copy}.
 */
public final class Binding {
    /** Stands for all bones, each as much as the mesh is close to it. */
    public static final int ALL_BONES = -1;

    private record Weighted(MeshData mesh, Armature armature, Skin skin) {
    }

    private record Bent(MeshData mesh, Armature armature, float[] place, MeshData result) {
    }

    private final float[] placeAtBinding;
    private final int bone;
    private Weighted weighted;
    private Bent bent;

    /**
     * @param place from the mesh to the armature at this moment; later the mesh may move without other weights
     * @param bone  the id of the only bone that moves the mesh, which is not bent then, or {@link #ALL_BONES}
     */
    public Binding(float[] place, int bone) {
        this.placeAtBinding = place.clone();
        this.bone = bone;
    }

    public float[] placeAtBinding() {
        return placeAtBinding.clone();
    }

    /** The id of the only bone that moves the mesh, or {@link #ALL_BONES}. */
    public int bone() {
        return bone;
    }

    /** The same for another object. */
    public Binding copy() {
        return new Binding(placeAtBinding, bone);
    }

    /**
     * The mesh as the pose of the bones bends it. Asking again for the same gives the same object.
     *
     * @param place from the mesh to the armature now
     */
    public synchronized MeshData bend(MeshData mesh, Armature armature, float[] place) {
        if (!armature.isPosed() || armature.bones().isEmpty()) {
            return mesh;
        }
        if (bent == null || bent.mesh != mesh || bent.armature != armature || !Arrays.equals(bent.place, place)) {
            float[] back;
            try {
                back = Matrix4f.invert(place);
            } catch (ArithmeticException e) {
                return mesh; // scaled to nothing
            }
            Skin skin = skin(mesh, armature, place);
            float[][] moves = armature.moves();
            float[][] matrices = new float[moves.length][];
            for (int b = 0; b < moves.length; b++) {
                matrices[b] = Matrix4f.multiply(back,
                        Matrix4f.multiply(moves[b], translation(armature.bones().get(b).head())));
            }
            Rig.Pose pose = new Rig.Pose(matrices, new float[][] { {} });
            bent = new Bent(mesh, armature, place.clone(), Deformer.deform(mesh, List.of(), skin, pose, 0, this));
        }
        return bent.result;
    }

    /**
     * What a model file needs to bend the mesh in the same way. Its joints are the numbers of the bones; each has
     * its origin at the head of the bone and no turn of its own.
     */
    public synchronized Skin skin(MeshData mesh, Armature armature, float[] place) {
        if (weighted == null || weighted.mesh != mesh || !weighted.armature.hasSameRest(armature)) {
            weighted = new Weighted(mesh, armature, weights(mesh, armature));
        }
        int count = armature.bones().size();
        int[] joints = new int[count];
        float[][] inverseBind = new float[count][];
        for (int b = 0; b < count; b++) {
            joints[b] = b;
            inverseBind[b] = Matrix4f.multiply(translation(armature.bones().get(b).head().scale(-1)), place);
        }
        return new Skin(joints, inverseBind, weighted.skin.vertexJoints(), weighted.skin.weights());
    }

    /** Without matrices. If the only bone was deleted, all others do its work. */
    private Skin weights(MeshData mesh, Armature armature) {
        int only = armature.bones().stream().map(Bone::id).toList().indexOf(bone);
        if (only < 0) {
            return BoneHeat.weights(mesh, placeAtBinding, armature);
        }
        int[] joints = new int[mesh.vertexCount()];
        float[] weights = new float[joints.length];
        Arrays.fill(joints, only);
        Arrays.fill(weights, 1.0f);
        return new Skin(new int[0], new float[0][], joints, weights);
    }

    private static float[] translation(Vector3f by) {
        float[] matrix = Matrix4f.identity();
        matrix[12] = by.x();
        matrix[13] = by.y();
        matrix[14] = by.z();
        return matrix;
    }
}
