package com.simplerender.asset.polygon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Finds the parts of a mesh that belong together, to select them. */
public final class MeshLoops {
    private MeshLoops() {
    }

    /**
     * The edges in line with an edge: straight on through vertices with four edges, or for an edge with only one
     * face, along the border.
     */
    public static Set<Integer> edgeLoop(PolygonMesh mesh, int start) {
        List<List<EdgeUses.Use>> uses = EdgeUses.of(mesh);
        List<List<Integer>> atVertex = new ArrayList<>();
        for (int v = 0; v < mesh.vertices().size(); v++) {
            atVertex.add(new ArrayList<>(4));
        }
        for (int e = 0; e < mesh.edges().size(); e++) {
            atVertex.get(mesh.edges().get(e).a()).add(e);
            atVertex.get(mesh.edges().get(e).b()).add(e);
        }
        boolean border = uses.get(start).size() == 1;
        Set<Integer> loop = new HashSet<>(Set.of(start));
        for (int end : new int[] { mesh.edges().get(start).a(), mesh.edges().get(start).b() }) {
            int edge = start;
            int vertex = end;
            while (true) {
                int current = edge;
                List<Integer> next;
                if (border) {
                    next = atVertex.get(vertex).stream()
                            .filter(e -> e != current && uses.get(e).size() == 1).toList();
                } else if (atVertex.get(vertex).size() == 4
                        && atVertex.get(vertex).stream().allMatch(e -> uses.get(e).size() == 2)) {
                    Set<Integer> beside =
                            uses.get(current).stream().map(EdgeUses.Use::face).collect(Collectors.toSet());
                    next = atVertex.get(vertex).stream()
                            .filter(e -> uses.get(e).stream().noneMatch(use -> beside.contains(use.face()))).toList();
                } else {
                    break;
                }
                if (next.size() != 1 || !loop.add(next.getFirst())) {
                    break;
                }
                edge = next.getFirst();
                Edge ends = mesh.edges().get(edge);
                vertex = ends.a() == vertex ? ends.b() : ends.a();
            }
        }
        return loop;
    }

    /** The row of four-sided faces that goes across an edge. */
    public static Set<Integer> faceLoop(PolygonMesh mesh, int edge) {
        return LoopCut.row(mesh, edge).steps().stream().map(LoopCut.Step::face).collect(Collectors.toSet());
    }

    /** All vertices that are connected with a vertex by faces, and that one. */
    public static Set<Integer> linked(PolygonMesh mesh, int start) {
        List<List<Face>> atVertex = new ArrayList<>();
        for (int v = 0; v < mesh.vertices().size(); v++) {
            atVertex.add(new ArrayList<>(4));
        }
        for (Face face : mesh.faces()) {
            for (int vertex : face.vertices()) {
                atVertex.get(vertex).add(face);
            }
        }
        Set<Integer> linked = new HashSet<>(Set.of(start));
        Deque<Integer> open = new ArrayDeque<>(linked);
        while (!open.isEmpty()) {
            for (Face face : atVertex.get(open.pop())) {
                for (int vertex : face.vertices()) {
                    if (linked.add(vertex)) {
                        open.push(vertex);
                    }
                }
            }
        }
        return linked;
    }
}
