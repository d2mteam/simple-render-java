package com.simplerender.animation;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * How one mesh object of a model moves: it follows a node of the {@link Rig}, and may be bent by a {@link Skin} and
 * morph targets. Immutable, apart from remembering the latest pose.
 *
 * <p>The object is compared by identity: its posed meshes carry it as their key, so it stands for "the same mesh,
 * one frame later". Objects with different clips have different motions.
 *
 * <p>The {@link #copy} number tells which parts belong together: all meshes of one model that was added to the scene
 * have the same one, so that they can change their clip together.
 */
public final class MeshMotion {

    /**
     * The mesh at one moment.
     *
     * @param mesh   the deformed mesh, or {@code null} if the mesh keeps its shape
     * @param matrix takes the place of the object's local matrix
     */
    public record Posed(MeshData mesh, float[] matrix) {
    }

    private record Computed(double time, Posed posed) {
    }

    private static final AtomicLong NEXT_COPY = new AtomicLong(1);

    private final Rig rig;
    private final int node;
    private final MeshData base;
    private final Skin skin;
    private final List<MorphTarget> targets;
    private final int clip;
    private final Vector3f origin;
    private final long copy;
    private volatile Computed latest;

    /**
     * @param node   the node the mesh hangs on
     * @param base   the mesh as stored in the file, before skin and morph targets
     * @param skin   or {@code null}
     * @param clip   index in the rig's clips, or -1 for the rest pose
     * @param origin the translation that was moved from the file's matrix into the object's own transform
     * @param copy   see {@link #newCopy}
     */
    public MeshMotion(Rig rig, int node, MeshData base, Skin skin, List<MorphTarget> targets, int clip,
            Vector3f origin, long copy) {
        this.rig = rig;
        this.node = node;
        this.base = base;
        this.skin = skin;
        this.targets = List.copyOf(targets);
        this.clip = clip;
        this.origin = origin;
        this.copy = copy;
    }

    /** A number for the parts of one more copy of a model. */
    public static long newCopy() {
        return NEXT_COPY.getAndIncrement();
    }

    public long copy() {
        return copy;
    }

    public Rig rig() {
        return rig;
    }

    public int node() {
        return node;
    }

    public MeshData base() {
        return base;
    }

    /** {@code null} if the mesh has no skeleton. */
    public Skin skin() {
        return skin;
    }

    public List<MorphTarget> targets() {
        return targets;
    }

    /** Index of the playing clip in {@link Rig#clips()}, or -1 for the rest pose. */
    public int clip() {
        return clip;
    }

    public Vector3f origin() {
        return origin;
    }

    public MeshMotion withClip(int clip) {
        return new MeshMotion(rig, node, base, skin, targets, clip, origin, copy);
    }

    public MeshMotion withOrigin(Vector3f origin) {
        return new MeshMotion(rig, node, base, skin, targets, clip, origin, copy);
    }

    public MeshMotion withCopy(long copy) {
        return new MeshMotion(rig, node, base, skin, targets, clip, origin, copy);
    }

    /** Roughly how much memory only this motion holds while {@code kept}, which may be {@code null}, is in use. */
    public long bytesBeside(MeshMotion kept) {
        if (kept == this) {
            return 0L;
        }
        Computed computed = latest;
        long bytes = computed == null || computed.posed().mesh() == null ? 0L : computed.posed().mesh().bytes();
        if (kept == null || kept.base != base) {
            bytes += base.bytes();
            for (MorphTarget target : targets) {
                bytes += 4L * (length(target.positions()) + length(target.normals()) + length(target.tangents()));
            }
            if (skin != null) {
                bytes += 4L * (skin.vertexJoints().length + skin.weights().length);
            }
        }
        return bytes;
    }

    private static int length(float[] values) {
        return values == null ? 0 : values.length;
    }

    /** The mesh at a time on the clock. Asking again for the same time gives the same objects. */
    public Posed pose(double seconds) {
        Computed computed = latest;
        if (computed == null || computed.time() != seconds) {
            computed = new Computed(seconds, compute(seconds));
            latest = computed;
        }
        return computed.posed();
    }

    private Posed compute(double seconds) {
        Rig.Pose pose = rig.pose(clip, seconds);
        float[] matrix = Matrix4f.identity();
        matrix[12] = -origin.x();
        matrix[13] = -origin.y();
        matrix[14] = -origin.z();
        if (skin == null) { // a skinned mesh is placed by its joints alone
            matrix = Matrix4f.multiply(matrix, pose.matrices()[node]);
        }
        boolean deforms = skin != null || !targets.isEmpty();
        return new Posed(deforms ? Deformer.deform(base, targets, skin, pose, node, this) : null, matrix);
    }
}
