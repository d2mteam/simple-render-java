package com.simplerender.animation;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Finds out how much each bone moves each vertex of a mesh, as "automatic weights" do in Blender: every bone warms
 * the part of the surface that it is closest to, and the heat spreads along the surface. So the weights of two bones
 * fade into each other where they meet, while an arm does not pull at the side of the body next to it. From Baran
 * and Popović, "Automatic Rigging and Animation of 3D Characters", 2007.
 */
final class BoneHeat {
    /** How many bones can move a vertex; other programs often allow no more. */
    static final int BONES_PER_VERTEX = 4;
    /** Bones that do less than this are left out. */
    private static final float SMALLEST_WEIGHT = 0.01f;
    private static final int MAX_STEPS = 1000;

    // The surface. Vertices that only differ in their normal or their place on a texture are one point.
    private final int[] pointOf; // for each vertex of the mesh
    private final int pointCount;
    private final double[] places;
    private final int[] edges; // {from, to} of each side of each triangle
    private final double[] conduction; // of each edge
    private final double[] sum; // of the conduction around each point
    private final double[] area; // around each point
    private final double[] normals;
    // The result, for each point
    private final int[] bones;
    private final float[] weights;

    private BoneHeat(MeshData mesh, float[] toArmature) {
        float[] positions = mesh.positions();
        pointOf = new int[mesh.vertexCount()];
        Map<Vector3f, Integer> points = new HashMap<>();
        for (int v = 0; v < pointOf.length; v++) {
            // Adding zero makes -0 the same as 0.
            pointOf[v] = points.computeIfAbsent(new Vector3f(positions[v * 3] + 0.0f, positions[v * 3 + 1] + 0.0f,
                    positions[v * 3 + 2] + 0.0f), place -> points.size());
        }
        pointCount = points.size();
        places = new double[pointCount * 3];
        points.forEach((place, i) -> {
            Vector3f p = Matrix4f.transformPoint(toArmature, place);
            places[i * 3] = p.x();
            places[i * 3 + 1] = p.y();
            places[i * 3 + 2] = p.z();
        });
        int[] indices = mesh.indices();
        edges = new int[indices.length * 2];
        conduction = new double[indices.length];
        sum = new double[pointCount];
        area = new double[pointCount];
        normals = new double[pointCount * 3];
        for (int i = 0; i < indices.length; i += 3) {
            addTriangle(i, pointOf[indices[i]], pointOf[indices[i + 1]], pointOf[indices[i + 2]],
                    Matrix4f.isMirroring(toArmature) ? -1 : 1);
        }
        bones = new int[pointCount * BONES_PER_VERTEX];
        weights = new float[pointCount * BONES_PER_VERTEX];
    }

    /**
     * The bones that move each vertex, as indices in {@code armature.bones()}, and how much they do. There are
     * {@link #BONES_PER_VERTEX} of them for every vertex; the matrices of the skin are left empty.
     *
     * @param toArmature takes the mesh to where it is in the space of the armature
     */
    static Skin weights(MeshData mesh, float[] toArmature, Armature armature) {
        BoneHeat heat = new BoneHeat(mesh, toArmature);
        heat.spread(armature.bones());
        int[] bones = new int[heat.pointOf.length * BONES_PER_VERTEX];
        float[] weights = new float[bones.length];
        for (int v = 0; v < heat.pointOf.length; v++) {
            System.arraycopy(heat.bones, heat.pointOf[v] * BONES_PER_VERTEX, bones, v * BONES_PER_VERTEX,
                    BONES_PER_VERTEX);
            System.arraycopy(heat.weights, heat.pointOf[v] * BONES_PER_VERTEX, weights, v * BONES_PER_VERTEX,
                    BONES_PER_VERTEX);
        }
        return new Skin(new int[0], new float[0][], bones, weights);
    }

    // ---- The surface ------------------------------------------------------------------------

    private void addTriangle(int at, int a, int b, int c, int side) {
        double[] ab = between(a, b);
        double[] ac = between(a, c);
        double[] normal = { side * (ab[1] * ac[2] - ab[2] * ac[1]), side * (ab[2] * ac[0] - ab[0] * ac[2]),
            side * (ab[0] * ac[1] - ab[1] * ac[0]) }; // as long as twice the area
        double twiceArea = Math.sqrt(dot(normal, normal));
        for (int point : new int[] { a, b, c }) {
            area[point] += twiceArea / 6;
            for (int axis = 0; axis < 3; axis++) {
                normals[point * 3 + axis] += normal[axis];
            }
        }
        addEdge(at, a, b, dot(between(c, a), between(c, b)), twiceArea);
        addEdge(at + 1, b, c, dot(between(a, b), between(a, c)), twiceArea);
        addEdge(at + 2, c, a, dot(between(b, c), between(b, a)), twiceArea);
    }

    /** An edge conducts heat with the cotangent of the angle opposite to it; that is the discrete Laplacian. */
    private void addEdge(int at, int from, int to, double cosine, double sine) {
        edges[at * 2] = from;
        edges[at * 2 + 1] = to;
        conduction[at] = sine > 0 ? 0.5 * Math.clamp(cosine / sine, 0, 100) : 0;
        sum[from] += conduction[at];
        sum[to] += conduction[at];
    }

    private double[] between(int from, int to) {
        return new double[] { places[to * 3] - places[from * 3], places[to * 3 + 1] - places[from * 3 + 1],
            places[to * 3 + 2] - places[from * 3 + 2] };
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    // ---- Heat -------------------------------------------------------------------------------

    private void spread(List<Bone> all) {
        // How warm the closest bones make each point: they share the heat, which is stronger close to a bone.
        double[] strength = new double[pointCount];
        double[][] shares = new double[all.size()][];
        double[][] distances = new double[all.size()][pointCount];
        double tiny = 1e-4 * size();
        IntStream.range(0, all.size()).parallel().forEach(b -> {
            for (int i = 0; i < pointCount; i++) {
                distances[b][i] = Math.max(distance(i, all.get(b)), tiny);
            }
        });
        for (int i = 0; i < pointCount; i++) {
            double closest = Double.MAX_VALUE;
            for (double[] distance : distances) {
                closest = Math.min(closest, distance[i]);
            }
            int count = 0;
            for (double[] distance : distances) {
                count += distance[i] <= closest * 1.0001 ? 1 : 0;
            }
            strength[i] = Math.max(area[i], tiny * tiny) / (closest * closest);
            for (int b = 0; b < distances.length; b++) {
                if (distances[b][i] <= closest * 1.0001) {
                    shares[b] = shares[b] == null ? new double[pointCount] : shares[b];
                    shares[b][i] = 1.0 / count;
                }
            }
        }
        IntStream.range(0, all.size()).parallel().filter(b -> shares[b] != null)
                .forEach(b -> keep(b, warmth(strength, shares[b])));
        normalise();
    }

    private double size() {
        double[] low = { Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE };
        double[] high = { -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };
        for (int i = 0; i < places.length; i++) {
            low[i % 3] = Math.min(low[i % 3], places[i]);
            high[i % 3] = Math.max(high[i % 3], places[i]);
        }
        return pointCount == 0 ? 1 : Math.max(high[0] - low[0], Math.max(high[1] - low[1], high[2] - low[2]));
    }

    /** From a point to a bone, but much longer if the bone is in front of the surface instead of behind it. */
    private double distance(int point, Bone bone) {
        double[] from = new double[3]; // from the head to the point
        double[] along = { bone.tail().x() - bone.head().x(), bone.tail().y() - bone.head().y(),
            bone.tail().z() - bone.head().z() };
        from[0] = places[point * 3] - bone.head().x();
        from[1] = places[point * 3 + 1] - bone.head().y();
        from[2] = places[point * 3 + 2] - bone.head().z();
        double squared = dot(along, along);
        double part = squared > 0 ? Math.clamp(dot(from, along) / squared, 0, 1) : 0;
        for (int axis = 0; axis < 3; axis++) {
            from[axis] -= part * along[axis]; // now from the closest place on the bone
        }
        double[] normal = { normals[point * 3], normals[point * 3 + 1], normals[point * 3 + 2] };
        double length = Math.sqrt(dot(from, from));
        double lengths = length * Math.sqrt(dot(normal, normal));
        double cosine = lengths > 0 ? dot(from, normal) / lengths : 1;
        return length / (0.5 * (cosine + 1.001));
    }

    /**
     * How warm one bone makes each point, from 0 to 1, once nothing changes any more: the solution w of
     * (Laplacian + strength) w = strength * share, by the method of conjugate gradients.
     */
    private double[] warmth(double[] strength, double[] share) {
        double[] w = share.clone();
        double[] rest = new double[pointCount];
        double[] step = new double[pointCount];
        double[] result = new double[pointCount];
        multiply(strength, w, result);
        double error = 0;
        double whole = 0;
        for (int i = 0; i < pointCount; i++) {
            double wanted = strength[i] * share[i];
            rest[i] = wanted - result[i];
            step[i] = rest[i] / (sum[i] + strength[i]);
            error += rest[i] * step[i];
            whole += wanted * wanted / (sum[i] + strength[i]);
        }
        for (int n = 0; n < MAX_STEPS && error > 1e-8 * whole; n++) {
            multiply(strength, step, result);
            double length = error / dot(step, result);
            double before = error;
            error = 0;
            for (int i = 0; i < pointCount; i++) {
                w[i] += length * step[i];
                rest[i] -= length * result[i];
                error += rest[i] * rest[i] / (sum[i] + strength[i]);
            }
            for (int i = 0; i < pointCount; i++) {
                step[i] = rest[i] / (sum[i] + strength[i]) + error / before * step[i];
            }
        }
        return w;
    }

    private void multiply(double[] strength, double[] w, double[] result) {
        for (int i = 0; i < pointCount; i++) {
            result[i] = strength[i] * w[i];
        }
        for (int e = 0; e < conduction.length; e++) {
            double flow = conduction[e] * (w[edges[e * 2]] - w[edges[e * 2 + 1]]);
            result[edges[e * 2]] += flow;
            result[edges[e * 2 + 1]] -= flow;
        }
    }

    // ---- The strongest bones ----------------------------------------------------------------

    /** Puts a bone among the strongest ones of each point where it belongs there; they are sorted. */
    private synchronized void keep(int bone, double[] warmth) {
        for (int i = 0; i < pointCount; i++) {
            float weight = (float) warmth[i];
            int first = i * BONES_PER_VERTEX;
            int k = first + BONES_PER_VERTEX - 1;
            if (weight < SMALLEST_WEIGHT || weight <= weights[k]) {
                continue;
            }
            for (; k > first && weights[k - 1] < weight; k--) {
                weights[k] = weights[k - 1];
                bones[k] = bones[k - 1];
            }
            weights[k] = weight;
            bones[k] = bone;
        }
    }

    private void normalise() {
        for (int first = 0; first < weights.length; first += BONES_PER_VERTEX) {
            float sum = 0;
            for (int k = first; k < first + BONES_PER_VERTEX; k++) {
                sum += weights[k];
            }
            for (int k = first; k < first + BONES_PER_VERTEX; k++) {
                weights[k] = sum > 0 ? weights[k] / sum : k == first ? 1 : 0;
            }
        }
    }
}
