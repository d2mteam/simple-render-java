package com.simplerender.animation;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Ties a mesh to the bones of an {@link Armature}, which bend it from then on, or to one of them. How much each bone
 * moves each vertex is found out when it is needed, and again when the shape of the mesh or of the armature has
 * changed. Immutable, apart from remembering that and the latest bent mesh; so every mesh in the scene needs a binding
 * of its own, see {@link #copy}.
 */
public final class Binding {
    /** Stands for all bones, each as much as the mesh is close to it. */
    public static final int ALL_BONES = -1;

    /** Finds out weights ahead of time, for one mesh after the other: each of them keeps all cores busy. */
    private static final Executor BACKGROUND = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("bone-weights").daemon().factory());

    /** How much each bone moves each vertex of a mesh. Found out once, by the first thread that has to know. */
    private final class Weights {
        private final MeshData mesh;
        private final Armature armature;
        private volatile Skin skin; // without matrices; null until it is known

        Weights(MeshData mesh, Armature armature, Skin skin) {
            this.mesh = mesh;
            this.armature = armature;
            this.skin = skin;
        }

        boolean areFor(MeshData mesh, Armature armature) {
            return this.mesh == mesh && this.armature.hasSameRest(armature);
        }

        boolean areKnown() {
            return skin != null;
        }

        /** Waits until they are known. */
        synchronized Skin get() {
            if (skin == null) {
                // If the only bone was deleted, all others do its work.
                int only = armature.bones().stream().map(Bone::id).toList().indexOf(bone);
                skin = only < 0 ? BoneHeat.weights(mesh, placeAtBinding, armature) : allOn(only);
            }
            return skin;
        }

        private Skin allOn(int only) {
            int[] joints = new int[mesh.vertexCount()];
            float[] weights = new float[joints.length];
            Arrays.fill(joints, only);
            Arrays.fill(weights, 1.0f);
            return new Skin(new int[0], new float[0][], joints, weights);
        }
    }

    private record Bent(MeshData mesh, Armature armature, float[] place, MeshData result) {
    }

    private final float[] placeAtBinding;
    private final int bone;
    private volatile Weights weights; // those that were needed at last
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
        Binding copy = new Binding(placeAtBinding, bone);
        Weights known = weights;
        if (known != null && known.areKnown()) {
            copy.weights = copy.new Weights(known.mesh, known.armature, known.skin);
        }
        return copy;
    }

    /**
     * The mesh as the pose of the bones bends it. Asking again for the same gives the same object. After another
     * change than of the pose, a large mesh takes a moment.
     *
     * @param place from the mesh to the armature now
     */
    public MeshData bend(MeshData mesh, Armature armature, float[] place) {
        return armature.isPosed() ? bend(weights(mesh, armature).get(), mesh, armature, place) : mesh;
    }

    /**
     * As {@link #bend}, for a view that must not stop. While it is being found out how the bones move the vertices,
     * this is the mesh as they have bent it before.
     */
    public synchronized MeshData preview(MeshData mesh, Armature armature, float[] place) {
        Weights needed = weights(mesh, armature); // before anything is posed, so that they are known by then
        if (!armature.isPosed()) {
            bent = null; // the next pose has nothing to do with the last one
            return mesh;
        }
        if (!needed.areKnown()) {
            return bent == null ? mesh : bent.result;
        }
        return bend(needed.get(), mesh, armature, place);
    }

    private synchronized MeshData bend(Skin weights, MeshData mesh, Armature armature, float[] place) {
        if (bent == null || bent.mesh != mesh || bent.armature != armature || !Arrays.equals(bent.place, place)) {
            float[] back;
            try {
                back = Matrix4f.invert(place);
            } catch (ArithmeticException e) {
                return mesh; // scaled to nothing
            }
            float[][] moves = armature.moves();
            float[][] matrices = new float[moves.length][];
            for (int b = 0; b < moves.length; b++) {
                matrices[b] = Matrix4f.multiply(back,
                        Matrix4f.multiply(moves[b], translation(armature.bones().get(b).head())));
            }
            Rig.Pose pose = new Rig.Pose(matrices, new float[][] { {} });
            // Only poses of the same mesh have the same triangles, so that they can take turns in one place.
            Object key = bent != null && bent.mesh == mesh ? bent.result.key() : new Object();
            bent = new Bent(mesh, armature, place.clone(),
                    Deformer.deform(mesh, List.of(), withMatrices(weights, armature, place), pose, 0, key));
        }
        return bent.result;
    }

    /**
     * What a model file needs to bend the mesh in the same way. Its joints are the numbers of the bones; each has
     * its origin at the head of the bone and no turn of its own.
     */
    public Skin skin(MeshData mesh, Armature armature, float[] place) {
        return withMatrices(weights(mesh, armature).get(), armature, place);
    }

    /** What is needed now. If it is not known yet, the background finds it out, unless someone needs it earlier. */
    private synchronized Weights weights(MeshData mesh, Armature armature) {
        if (weights == null || !weights.areFor(mesh, armature)) {
            Weights next = new Weights(mesh, armature, null);
            weights = next;
            BACKGROUND.execute(() -> {
                if (weights == next) { // nothing has changed since then
                    next.get();
                }
            });
        }
        return weights;
    }

    private static Skin withMatrices(Skin weights, Armature armature, float[] place) {
        int count = armature.bones().size();
        int[] joints = new int[count];
        float[][] inverseBind = new float[count][];
        for (int b = 0; b < count; b++) {
            joints[b] = b;
            inverseBind[b] = Matrix4f.multiply(translation(armature.bones().get(b).head().scale(-1)), place);
        }
        return new Skin(joints, inverseBind, weights.vertexJoints(), weights.weights());
    }

    private static float[] translation(Vector3f by) {
        float[] matrix = Matrix4f.identity();
        matrix[12] = by.x();
        matrix[13] = by.y();
        matrix[14] = by.z();
        return matrix;
    }
}
