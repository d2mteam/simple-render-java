package com.simplerender.asset.polygon;

import java.util.Arrays;

/** Puts together a face from corners of another one and from points on its edges. */
final class FaceBuilder {
    private final Face source;
    private int[] vertices = new int[8];
    private float[] uvs;
    private boolean[] sharp = new boolean[8];
    private int size;

    /** @param source the face whose UVs the new one gets */
    FaceBuilder(Face source) {
        this.source = source;
        this.uvs = source.uvs() == null ? null : new float[8 * Face.UV_SIZE];
    }

    /** A vertex at the place of a corner of the source. {@code sharpEdge} is for the edge to the next one. */
    FaceBuilder corner(int vertex, int corner, boolean sharpEdge) {
        return between(vertex, corner, corner, 0.0f, sharpEdge);
    }

    /** A vertex part of the way from one corner of the source to another. */
    FaceBuilder between(int vertex, int from, int to, float t, boolean sharpEdge) {
        if (size == vertices.length) {
            vertices = Arrays.copyOf(vertices, size * 2);
            sharp = Arrays.copyOf(sharp, size * 2);
            uvs = uvs == null ? null : Arrays.copyOf(uvs, uvs.length * 2);
        }
        vertices[size] = vertex;
        sharp[size] = sharpEdge;
        if (uvs != null) {
            for (int channel = 0; channel < Face.UV_SIZE; channel++) {
                float start = source.uvs()[from * Face.UV_SIZE + channel];
                float end = source.uvs()[to * Face.UV_SIZE + channel];
                uvs[size * Face.UV_SIZE + channel] = start + (end - start) * t;
            }
        }
        size++;
        return this;
    }

    Face build() {
        return new Face(Arrays.copyOf(vertices, size), uvs == null ? null : Arrays.copyOf(uvs, size * Face.UV_SIZE),
                Arrays.copyOf(sharp, size));
    }
}
