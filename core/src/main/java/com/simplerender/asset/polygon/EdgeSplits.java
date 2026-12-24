package com.simplerender.asset.polygon;

import com.simplerender.math.Vector3f;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** New vertices on some edges of a mesh, shared by all faces at those edges. */
final class EdgeSplits {
    /** The new vertices on an edge, in order from one of its ends, and how far from it they are, from 0 to 1. */
    private record Split(int from, int[] vertices, float[] places) {
    }

    private final PolygonMesh mesh;
    private final List<Vector3f> vertices;
    private final Map<Integer, Split> splits = new HashMap<>();

    /** @param vertices those of the mesh, to which the new ones are added */
    EdgeSplits(PolygonMesh mesh, List<Vector3f> vertices) {
        this.mesh = mesh;
        this.vertices = vertices;
    }

    void split(int edge, int from, float[] places) {
        Edge ends = mesh.edges().get(edge);
        Vector3f start = mesh.vertices().get(from);
        Vector3f way = mesh.vertices().get(ends.a() == from ? ends.b() : ends.a()).subtract(start);
        int[] added = new int[places.length];
        for (int i = 0; i < places.length; i++) {
            added[i] = vertices.size();
            vertices.add(start.add(way.scale(places[i])));
        }
        splits.put(edge, new Split(from, added, places));
    }

    boolean isSplit(int edge) {
        return splits.containsKey(edge);
    }

    /** The {@code i}-th new vertex on the edge after a corner, going around the face. */
    int vertex(int face, int corner, int i) {
        Split split = splits.get(mesh.edgeAt(face, corner));
        boolean along = split.from == mesh.faces().get(face).vertices()[corner];
        return split.vertices[along ? i : split.vertices.length - 1 - i];
    }

    /** Puts the new vertices of the edge after a corner into a face, if there are any. */
    void addTo(FaceBuilder builder, int face, int corner) {
        Split split = splits.get(mesh.edgeAt(face, corner));
        if (split == null) {
            return;
        }
        Face source = mesh.faces().get(face);
        boolean along = split.from == source.vertices()[corner];
        for (int i = 0; i < split.vertices.length; i++) {
            float place = split.places[along ? i : split.places.length - 1 - i];
            builder.between(vertex(face, corner, i), corner, (corner + 1) % source.size(),
                    along ? place : 1.0f - place, source.sharp()[corner]);
        }
    }

    /** A face with the new vertices as extra corners; the same face if none of its edges was split. */
    Face expanded(int face) {
        Face source = mesh.faces().get(face);
        boolean touched = false;
        for (int i = 0; i < source.size(); i++) {
            touched |= isSplit(mesh.edgeAt(face, i));
        }
        if (!touched) {
            return source;
        }
        FaceBuilder builder = new FaceBuilder(source);
        for (int i = 0; i < source.size(); i++) {
            addTo(builder.corner(source.vertices()[i], i, source.sharp()[i]), face, i);
        }
        return builder.build();
    }
}
