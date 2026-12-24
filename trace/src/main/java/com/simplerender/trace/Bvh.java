package com.simplerender.trace;

import java.util.concurrent.RecursiveAction;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

/**
 * Finds the triangle that a ray hits, with a tree of bounding boxes. Each node is split where the surface area
 * heuristic expects the least work, tried at the borders of {@value #BINS} bins. Triangles and nodes are kept in
 * flat arrays, and a search allocates nothing.
 */
final class Bvh {
    private static final int BINS = 16;
    private static final int LEAF_SIZE = 4;
    private static final int MAX_DEPTH = 60;
    /** Nodes with more triangles than this build their two halves at the same time. */
    private static final int PARALLEL_SIZE = 4096;

    /** Per triangle, in the order of the leaves: first corner and the two edges from it. */
    private final float[] triangles;
    /** Per triangle in the order of the leaves: its number in what the tree was built from. */
    private final int[] original;
    private final boolean[] opaque;
    private final float[] bounds; // min x, y, z, max x, y, z of each node
    private final int[] start;    // inner node: its first child, the second follows; leaf: its first triangle
    private final int[] count;    // 0 for an inner node

    /** The nearest hit of a ray, and the memory a search needs. One per thread. */
    static final class Hit {
        private final int[] stack = new int[MAX_DEPTH + 4];
        float distance;
        int triangle = -1; // as given to the constructor
        private int slot;
        float u;
        float v;
        private float ox;
        private float oy;
        private float oz;
        private float dx;
        private float dy;
        private float dz;
    }

    /** What {@link #occlusion} can find. */
    enum Occlusion {
        CLEAR,
        /** Only triangles that may let light through are in the way. */
        FILTERED,
        BLOCKED
    }

    /**
     * @param vertices 9 numbers per triangle, its three corners
     * @param solid    per triangle: whether nothing gets through it
     */
    Bvh(float[] vertices, boolean[] solid) {
        int size = vertices.length / 9;
        Builder builder = new Builder(vertices, size);
        builder.new Task(0, 0, size, 0).invoke();
        bounds = builder.bounds;
        start = builder.start;
        count = builder.count;
        original = builder.order;
        triangles = new float[size * 9];
        opaque = new boolean[size];
        IntStream.range(0, size).parallel().forEach(i -> {
            int from = original[i] * 9;
            for (int k = 0; k < 3; k++) {
                triangles[i * 9 + k] = vertices[from + k];
                triangles[i * 9 + 3 + k] = vertices[from + 3 + k] - vertices[from + k];
                triangles[i * 9 + 6 + k] = vertices[from + 6 + k] - vertices[from + k];
            }
            opaque[i] = solid[original[i]];
        });
    }

    /** Puts the nearest hit between the two distances into {@code hit}; returns whether there is one. */
    boolean closest(Hit hit, float ox, float oy, float oz, float dx, float dy, float dz, float min, float max) {
        aim(hit, ox, oy, oz, dx, dy, dz);
        hit.distance = max;
        hit.triangle = -1;
        if (original.length == 0) {
            return false;
        }
        float ix = 1.0f / dx;
        float iy = 1.0f / dy;
        float iz = 1.0f / dz;
        int[] stack = hit.stack;
        int top = 0;
        int node = 0;
        if (enter(0, hit, ix, iy, iz, min) >= hit.distance) {
            return false;
        }
        while (true) {
            if (count[node] > 0) {
                for (int i = start[node], end = i + count[node]; i < end; i++) {
                    float distance = intersect(i, hit);
                    if (distance > min && distance < hit.distance) {
                        hit.distance = distance;
                        hit.triangle = original[i];
                        hit.slot = i;
                    }
                }
            } else {
                int near = start[node];
                int far = near + 1;
                float nearAt = enter(near, hit, ix, iy, iz, min);
                float farAt = enter(far, hit, ix, iy, iz, min);
                if (farAt < nearAt) {
                    int node2 = near;
                    near = far;
                    far = node2;
                    float at = nearAt;
                    nearAt = farAt;
                    farAt = at;
                }
                if (nearAt < hit.distance) {
                    if (farAt < hit.distance) {
                        stack[top++] = far;
                    }
                    node = near;
                    continue;
                }
            }
            if (top == 0) {
                break;
            }
            node = stack[--top];
        }
        if (hit.triangle < 0) {
            return false;
        }
        barycentric(hit);
        return true;
    }

    /** Whether something is between the two distances. Stops at the first opaque triangle. */
    Occlusion occlusion(Hit hit, float ox, float oy, float oz, float dx, float dy, float dz, float min, float max) {
        aim(hit, ox, oy, oz, dx, dy, dz);
        hit.distance = max;
        if (original.length == 0) {
            return Occlusion.CLEAR;
        }
        float ix = 1.0f / dx;
        float iy = 1.0f / dy;
        float iz = 1.0f / dz;
        int[] stack = hit.stack;
        int top = 0;
        stack[top++] = 0;
        Occlusion result = Occlusion.CLEAR;
        while (top > 0) {
            int node = stack[--top];
            if (enter(node, hit, ix, iy, iz, min) >= max) {
                continue;
            }
            if (count[node] == 0) {
                stack[top++] = start[node];
                stack[top++] = start[node] + 1;
                continue;
            }
            for (int i = start[node], end = i + count[node]; i < end; i++) {
                float distance = intersect(i, hit);
                if (distance > min && distance < max) {
                    if (opaque[i]) {
                        return Occlusion.BLOCKED;
                    }
                    result = Occlusion.FILTERED;
                }
            }
        }
        return result;
    }

    private static void aim(Hit hit, float ox, float oy, float oz, float dx, float dy, float dz) {
        hit.ox = ox;
        hit.oy = oy;
        hit.oz = oz;
        hit.dx = dx;
        hit.dy = dy;
        hit.dz = dz;
    }

    /** Where the ray enters the box of a node, or infinity if it misses it. */
    private float enter(int node, Hit hit, float ix, float iy, float iz, float min) {
        int b = node * 6;
        float x0 = (bounds[b] - hit.ox) * ix;
        float x1 = (bounds[b + 3] - hit.ox) * ix;
        float y0 = (bounds[b + 1] - hit.oy) * iy;
        float y1 = (bounds[b + 4] - hit.oy) * iy;
        float z0 = (bounds[b + 2] - hit.oz) * iz;
        float z1 = (bounds[b + 5] - hit.oz) * iz;
        float near = Math.max(Math.max(Math.min(x0, x1), Math.min(y0, y1)), Math.max(Math.min(z0, z1), min));
        float far = Math.min(Math.min(Math.max(x0, x1), Math.max(y0, y1)), Math.max(z0, z1));
        // A little slack, so that rounding does not lose what lies on a face of the box.
        return near <= far * 1.000001f ? near : Float.POSITIVE_INFINITY;
    }

    /** Möller and Trumbore: the distance to the triangle, or -1. */
    private float intersect(int triangle, Hit hit) {
        int t = triangle * 9;
        float e1x = triangles[t + 3];
        float e1y = triangles[t + 4];
        float e1z = triangles[t + 5];
        float e2x = triangles[t + 6];
        float e2y = triangles[t + 7];
        float e2z = triangles[t + 8];
        float px = hit.dy * e2z - hit.dz * e2y;
        float py = hit.dz * e2x - hit.dx * e2z;
        float pz = hit.dx * e2y - hit.dy * e2x;
        float determinant = e1x * px + e1y * py + e1z * pz;
        if (determinant == 0.0f) {
            return -1.0f;
        }
        float inverse = 1.0f / determinant;
        float sx = hit.ox - triangles[t];
        float sy = hit.oy - triangles[t + 1];
        float sz = hit.oz - triangles[t + 2];
        float u = (sx * px + sy * py + sz * pz) * inverse;
        if (u < -1e-6f || u > 1.000001f) {
            return -1.0f;
        }
        float qx = sy * e1z - sz * e1y;
        float qy = sz * e1x - sx * e1z;
        float qz = sx * e1y - sy * e1x;
        float v = (hit.dx * qx + hit.dy * qy + hit.dz * qz) * inverse;
        if (v < -1e-6f || u + v > 1.000001f) {
            return -1.0f;
        }
        return (e2x * qx + e2y * qy + e2z * qz) * inverse;
    }

    /** Where on the triangle that was found the ray hits it. */
    private void barycentric(Hit hit) {
        int t = hit.slot * 9;
        float e1x = triangles[t + 3];
        float e1y = triangles[t + 4];
        float e1z = triangles[t + 5];
        float e2x = triangles[t + 6];
        float e2y = triangles[t + 7];
        float e2z = triangles[t + 8];
        float px = hit.dy * e2z - hit.dz * e2y;
        float py = hit.dz * e2x - hit.dx * e2z;
        float pz = hit.dx * e2y - hit.dy * e2x;
        float inverse = 1.0f / (e1x * px + e1y * py + e1z * pz);
        float sx = hit.ox - triangles[t];
        float sy = hit.oy - triangles[t + 1];
        float sz = hit.oz - triangles[t + 2];
        hit.u = (sx * px + sy * py + sz * pz) * inverse;
        hit.v = (hit.dx * (sy * e1z - sz * e1y) + hit.dy * (sz * e1x - sx * e1z)
                + hit.dz * (sx * e1y - sy * e1x)) * inverse;
    }

    private static final class Builder {
        private final float[] boxes;   // of each triangle
        private final float[] centers; // of each box
        final int[] order;
        final float[] bounds;
        final int[] start;
        final int[] count;
        private final AtomicInteger nodes = new AtomicInteger(1);

        Builder(float[] vertices, int size) {
            boxes = new float[size * 6];
            centers = new float[size * 3];
            order = IntStream.range(0, size).toArray();
            int capacity = Math.max(2 * size, 1);
            bounds = new float[capacity * 6];
            start = new int[capacity];
            count = new int[capacity];
            IntStream.range(0, size).parallel().forEach(i -> {
                for (int k = 0; k < 3; k++) {
                    float a = vertices[i * 9 + k];
                    float b = vertices[i * 9 + 3 + k];
                    float c = vertices[i * 9 + 6 + k];
                    boxes[i * 6 + k] = Math.min(a, Math.min(b, c));
                    boxes[i * 6 + 3 + k] = Math.max(a, Math.max(b, c));
                    centers[i * 3 + k] = 0.5f * (boxes[i * 6 + k] + boxes[i * 6 + 3 + k]);
                }
            });
        }

        /** Builds one node from the triangles {@code order[from..to)}. */
        @SuppressWarnings("serial")
        final class Task extends RecursiveAction {
            private final int node;
            private final int from;
            private final int to;
            private final int depth;

            Task(int node, int from, int to, int depth) {
                this.node = node;
                this.from = from;
                this.to = to;
                this.depth = depth;
            }

            @Override
            protected void compute() {
                float[] box = emptyBox();
                float[] centerBox = emptyBox();
                for (int i = from; i < to; i++) {
                    int triangle = order[i];
                    for (int k = 0; k < 3; k++) {
                        box[k] = Math.min(box[k], boxes[triangle * 6 + k]);
                        box[k + 3] = Math.max(box[k + 3], boxes[triangle * 6 + 3 + k]);
                        centerBox[k] = Math.min(centerBox[k], centers[triangle * 3 + k]);
                        centerBox[k + 3] = Math.max(centerBox[k + 3], centers[triangle * 3 + k]);
                    }
                }
                System.arraycopy(box, 0, bounds, node * 6, 6);
                int size = to - from;
                int middle = size <= LEAF_SIZE || depth >= MAX_DEPTH ? from : split(box, centerBox);
                if (middle == from) {
                    start[node] = from;
                    count[node] = size;
                    return;
                }
                int child = nodes.getAndAdd(2);
                start[node] = child;
                Task left = new Task(child, from, middle, depth + 1);
                Task right = new Task(child + 1, middle, to, depth + 1);
                if (size > PARALLEL_SIZE) {
                    invokeAll(left, right);
                } else {
                    left.compute();
                    right.compute();
                }
            }

            /** Orders the triangles into two groups and returns where the second starts. */
            private int split(float[] box, float[] centerBox) {
                int axis = 0;
                for (int k = 1; k < 3; k++) {
                    if (centerBox[k + 3] - centerBox[k] > centerBox[axis + 3] - centerBox[axis]) {
                        axis = k;
                    }
                }
                float low = centerBox[axis];
                float extent = centerBox[axis + 3] - low;
                if (!(extent > 0.0f)) {
                    return (from + to) >>> 1; // all in one place: any halves are as good as others
                }
                float scale = BINS / extent;
                int[] binCount = new int[BINS];
                float[][] binBox = new float[BINS][];
                for (int bin = 0; bin < BINS; bin++) {
                    binBox[bin] = emptyBox();
                }
                for (int i = from; i < to; i++) {
                    int triangle = order[i];
                    int bin = bin(triangle, axis, low, scale);
                    binCount[bin]++;
                    grow(binBox[bin], boxes, triangle * 6);
                }
                float[] rightArea = new float[BINS];
                float[] right = emptyBox();
                for (int bin = BINS - 1; bin > 0; bin--) {
                    grow(right, binBox[bin], 0);
                    rightArea[bin] = area(right);
                }
                float[] left = emptyBox();
                int leftCount = 0;
                float best = Float.POSITIVE_INFINITY;
                int bestBin = 0;
                for (int bin = 1; bin < BINS; bin++) {
                    grow(left, binBox[bin - 1], 0);
                    leftCount += binCount[bin - 1];
                    int rightCount = to - from - leftCount;
                    float cost = leftCount * area(left) + rightCount * rightArea[bin];
                    if (leftCount > 0 && rightCount > 0 && cost < best) {
                        best = cost;
                        bestBin = bin;
                    }
                }
                if (bestBin == 0 || best >= (to - from) * area(box) && to - from <= 2 * LEAF_SIZE) {
                    return from;
                }
                int i = from;
                int j = to;
                while (i < j) {
                    if (bin(order[i], axis, low, scale) < bestBin) {
                        i++;
                    } else {
                        int other = order[--j];
                        order[j] = order[i];
                        order[i] = other;
                    }
                }
                return i;
            }

            private int bin(int triangle, int axis, float low, float scale) {
                return Math.min((int) ((centers[triangle * 3 + axis] - low) * scale), BINS - 1);
            }
        }

        private static float[] emptyBox() {
            float far = Float.POSITIVE_INFINITY;
            return new float[] { far, far, far, -far, -far, -far };
        }

        private static void grow(float[] box, float[] other, int at) {
            for (int k = 0; k < 3; k++) {
                box[k] = Math.min(box[k], other[at + k]);
                box[k + 3] = Math.max(box[k + 3], other[at + 3 + k]);
            }
        }

        private static float area(float[] box) {
            float x = box[3] - box[0];
            float y = box[4] - box[1];
            float z = box[5] - box[2];
            return x < 0 ? 0 : x * y + y * z + z * x;
        }
    }
}
