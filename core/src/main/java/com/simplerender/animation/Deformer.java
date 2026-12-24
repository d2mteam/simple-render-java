package com.simplerender.animation;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import java.util.List;
import java.util.stream.IntStream;

/** Bends a mesh on the CPU: first the morph targets are added, then the skin. */
public final class Deformer {
    /** Vertices that one thread bends at a time; smaller meshes are not worth splitting. */
    private static final int CHUNK = 4096;

    private Deformer() {
    }

    /**
     * The mesh in a pose.
     *
     * @param skin or {@code null}
     * @param node the node the mesh hangs on, whose morph weights count
     * @param key  see {@link MeshData#key()}, may be {@code null}
     */
    public static MeshData deform(MeshData base, List<MorphTarget> targets, Skin skin, Rig.Pose pose, int node,
            Object key) {
        float[] positions = base.positions();
        float[] normals = base.normals();
        float[] tangents = base.tangents();
        float[] bitangents = base.bitangents();
        morph(targets, pose.weights()[node], positions, normals, tangents, bitangents);
        if (skin != null) {
            float[][] joints = new float[skin.joints().length][];
            for (int j = 0; j < joints.length; j++) {
                joints[j] = Matrix4f.multiply(pose.matrices()[skin.joints()[j]], skin.inverseBind()[j]);
            }
            int count = base.vertexCount();
            IntStream chunks = IntStream.range(0, (count + CHUNK - 1) / CHUNK);
            (count > CHUNK ? chunks.parallel() : chunks).forEach(chunk -> bend(skin, joints,
                    chunk * CHUNK, Math.min(count, (chunk + 1) * CHUNK), positions, normals, tangents, bitangents));
        }
        return base.deformed(positions, normals, tangents, bitangents, key);
    }

    private static void morph(List<MorphTarget> targets, float[] weights, float[] positions, float[] normals,
            float[] tangents, float[] bitangents) {
        boolean turns = targets.stream().anyMatch(t -> t.normals() != null || t.tangents() != null);
        float[] sides = turns ? sides(normals, tangents, bitangents) : null;
        for (int i = 0; i < Math.min(targets.size(), weights.length); i++) {
            float weight = weights[i];
            if (weight != 0) {
                add(positions, targets.get(i).positions(), weight);
                add(normals, targets.get(i).normals(), weight);
                add(tangents, targets.get(i).tangents(), weight);
            }
        }
        if (!turns) {
            return;
        }
        for (int v = 0; v < sides.length; v++) {
            int i = v * 3;
            normalize(normals, i, normals[i], normals[i + 1], normals[i + 2]);
            normalize(tangents, i, tangents[i], tangents[i + 1], tangents[i + 2]);
            normalize(bitangents, i,
                    sides[v] * (normals[i + 1] * tangents[i + 2] - normals[i + 2] * tangents[i + 1]),
                    sides[v] * (normals[i + 2] * tangents[i] - normals[i] * tangents[i + 2]),
                    sides[v] * (normals[i] * tangents[i + 1] - normals[i + 1] * tangents[i]));
        }
    }

    private static void add(float[] values, float[] differences, float weight) {
        if (differences != null) {
            for (int i = 0; i < values.length; i++) {
                values[i] += weight * differences[i];
            }
        }
    }

    /** For each vertex 1 or -1: the side of normal x tangent that the bitangent is on. */
    private static float[] sides(float[] n, float[] t, float[] b) {
        float[] sides = new float[n.length / 3];
        for (int v = 0; v < sides.length; v++) {
            int i = v * 3;
            float dot = (n[i + 1] * t[i + 2] - n[i + 2] * t[i + 1]) * b[i]
                    + (n[i + 2] * t[i] - n[i] * t[i + 2]) * b[i + 1]
                    + (n[i] * t[i + 1] - n[i + 1] * t[i]) * b[i + 2];
            sides[v] = dot < 0 ? -1 : 1;
        }
        return sides;
    }

    /** Moves the vertices by the weighted sum of their joints' matrices. */
    private static void bend(Skin skin, float[][] joints, int from, int to, float[] positions, float[] normals,
            float[] tangents, float[] bitangents) {
        int perVertex = skin.weights().length / (positions.length / 3);
        float[] m = new float[16];
        for (int v = from; v < to; v++) {
            for (int e = 0; e < 16; e++) {
                m[e] = 0;
            }
            for (int k = v * perVertex; k < (v + 1) * perVertex; k++) {
                float weight = skin.weights()[k];
                if (weight != 0) {
                    float[] joint = joints[skin.vertexJoints()[k]];
                    for (int e = 0; e < 15; e++) {
                        m[e] += weight * joint[e];
                    }
                }
            }
            int i = v * 3;
            float x = positions[i];
            float y = positions[i + 1];
            float z = positions[i + 2];
            positions[i] = m[0] * x + m[4] * y + m[8] * z + m[12];
            positions[i + 1] = m[1] * x + m[5] * y + m[9] * z + m[13];
            positions[i + 2] = m[2] * x + m[6] * y + m[10] * z + m[14];
            turn(m, tangents, i);
            turn(m, bitangents, i);
            turnNormal(m, normals, i);
        }
    }

    private static void turn(float[] m, float[] v, int i) {
        float x = v[i];
        float y = v[i + 1];
        float z = v[i + 2];
        normalize(v, i, m[0] * x + m[4] * y + m[8] * z, m[1] * x + m[5] * y + m[9] * z,
                m[2] * x + m[6] * y + m[10] * z);
    }

    /** Normals need the inverse transpose to stay upright under uneven scaling: here the matrix of cofactors. */
    private static void turnNormal(float[] m, float[] v, int i) {
        float ax = m[5] * m[10] - m[6] * m[9]; // the second column x the third
        float ay = m[6] * m[8] - m[4] * m[10];
        float az = m[4] * m[9] - m[5] * m[8];
        float bx = m[9] * m[2] - m[10] * m[1]; // the third x the first
        float by = m[10] * m[0] - m[8] * m[2];
        float bz = m[8] * m[1] - m[9] * m[0];
        float cx = m[1] * m[6] - m[2] * m[5]; // the first x the second
        float cy = m[2] * m[4] - m[0] * m[6];
        float cz = m[0] * m[5] - m[1] * m[4];
        float sign = m[0] * ax + m[1] * ay + m[2] * az < 0 ? -1 : 1; // mirroring turns the cofactors round
        float x = sign * v[i];
        float y = sign * v[i + 1];
        float z = sign * v[i + 2];
        normalize(v, i, ax * x + bx * y + cx * z, ay * x + by * y + cy * z, az * x + bz * y + cz * z);
    }

    private static void normalize(float[] target, int i, float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        float scale = length > 0 ? 1 / length : 0;
        target[i] = x * scale;
        target[i + 1] = y * scale;
        target[i + 2] = z * scale;
    }
}
