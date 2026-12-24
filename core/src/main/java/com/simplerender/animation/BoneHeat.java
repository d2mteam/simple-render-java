package com.simplerender.animation;

import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.Arrays;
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
    /** Bones that are only this much farther away than the closest one count as just as close. */
    private static final double JUST_AS_CLOSE = 1.0001;

    // The surface. Vertices that only differ in their normal or their place on a texture are one point.
    private final int[] pointOf; // for each vertex of the mesh
    private final int pointCount;
    private final double[] places;
    private final int[] edges; // {from, to} of each side of each triangle
    private final float[] conduction; // of each edge
    private final double[] area; // around each point
    private final double[] normals;
    // The result, for each point
    private final int[] bones;
    private final float[] weights;

    private BoneHeat(MeshData mesh, float[] toArmature) {
        int[] indices = mesh.indices();
        float[] positions = mesh.positions();
        pointOf = new int[mesh.vertexCount()];
        Arrays.fill(pointOf, -1);
        Map<Vector3f, Integer> points = new HashMap<>();
        // In the order of the triangles, so that neighbours are close to each other in memory, too.
        IntStream.concat(IntStream.of(indices), IntStream.range(0, pointOf.length)).filter(v -> pointOf[v] < 0)
                .forEach(v -> pointOf[v] = points.computeIfAbsent(place(positions, v), place -> points.size()));
        pointCount = points.size();
        places = new double[pointCount * 3];
        points.forEach((place, i) -> {
            Vector3f p = Matrix4f.transformPoint(toArmature, place);
            places[i * 3] = p.x();
            places[i * 3 + 1] = p.y();
            places[i * 3 + 2] = p.z();
        });
        edges = new int[indices.length * 2];
        conduction = new float[indices.length];
        area = new double[pointCount];
        normals = new double[pointCount * 3];
        int side = Matrix4f.isMirroring(toArmature) ? -1 : 1;
        for (int i = 0; i < indices.length; i += 3) {
            addTriangle(i, pointOf[indices[i]], pointOf[indices[i + 1]], pointOf[indices[i + 2]], side);
        }
        bones = new int[pointCount * BONES_PER_VERTEX];
        weights = new float[pointCount * BONES_PER_VERTEX];
    }

    private static Vector3f place(float[] positions, int vertex) {
        return new Vector3f(positions[vertex * 3] + 0.0f, positions[vertex * 3 + 1] + 0.0f,
                positions[vertex * 3 + 2] + 0.0f); // adding zero makes -0 the same as 0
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
        conduction[at] = sine > 0 ? (float) (0.5 * Math.clamp(cosine / sine, 0, 100)) : 0;
    }

    private double[] between(int from, int to) {
        return new double[] { places[to * 3] - places[from * 3], places[to * 3 + 1] - places[from * 3 + 1],
            places[to * 3 + 2] - places[from * 3 + 2] };
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    // ---- Heat -------------------------------------------------------------------------------

    /** The closest bones hold a point at their warmth, more strongly the closer they are; if several, they share. */
    private void spread(List<Bone> all) {
        double tiny = 1e-4 * size();
        double[] reach = new double[pointCount]; // the bones up to this distance are the closest ones
        int[] sharing = new int[pointCount];
        float[] hold = new float[pointCount];
        IntStream.range(0, pointCount).parallel().forEach(i -> {
            double[] distances = new double[all.size()];
            double closest = Double.MAX_VALUE;
            for (int b = 0; b < distances.length; b++) {
                distances[b] = Math.max(distance(i, all.get(b)), tiny);
                closest = Math.min(closest, distances[b]);
            }
            reach[i] = closest * JUST_AS_CLOSE;
            for (double distance : distances) {
                sharing[i] += distance <= reach[i] ? 1 : 0;
            }
            hold[i] = (float) (Math.max(area[i], tiny * tiny) / (closest * closest));
        });
        HeatSurface surface = new HeatSurface(edges, conduction, hold);
        IntStream.range(0, all.size()).parallel().forEach(b -> {
            float[] heat = new float[pointCount];
            for (int i = 0; i < pointCount; i++) {
                if (Math.max(distance(i, all.get(b)), tiny) <= reach[i]) {
                    heat[i] = hold[i] / sharing[i];
                }
            }
            keep(b, surface.warmth(heat));
        });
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
        double[] along = { bone.tail().x() - bone.head().x(), bone.tail().y() - bone.head().y(),
            bone.tail().z() - bone.head().z() };
        double[] from = { places[point * 3] - bone.head().x(), places[point * 3 + 1] - bone.head().y(),
            places[point * 3 + 2] - bone.head().z() }; // from the head to the point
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

    // ---- The strongest bones ----------------------------------------------------------------

    /** Puts a bone among the strongest ones of each point where it belongs there; they are sorted. */
    private synchronized void keep(int bone, float[] warmth) {
        for (int i = 0; i < pointCount; i++) {
            float weight = warmth[i];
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
