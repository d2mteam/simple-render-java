package com.simplerender.asset.polygon;

import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Some faces of a mesh and the line around them. Usually one border ends and one starts at every vertex of that
 * line; in models with some faces inside out, there may be only one of the two.
 */
final class Region {
    /**
     * An edge that only one face of the region has, in the direction in which that face runs along it: the region
     * is on its left.
     *
     * @param corner of the face, where the edge starts
     */
    record Border(int face, int corner, int from, int to) {
    }

    final Set<Integer> faces;
    final List<Border> borders = new ArrayList<>();
    final Map<Integer, Border> leaving = new HashMap<>();  // the border that starts at a vertex
    final Map<Integer, Border> arriving = new HashMap<>(); // the border that ends at a vertex
    /** Whether a face that is not in the region shares an edge with it. */
    final boolean hasNeighbours;

    Region(PolygonMesh mesh, Set<Integer> faces) {
        this.faces = faces;
        int[] inside = new int[mesh.edges().size()];
        boolean[] outside = new boolean[inside.length];
        for (int f = 0; f < mesh.faces().size(); f++) {
            for (int i = 0; i < mesh.faces().get(f).size(); i++) {
                int edge = mesh.edgeAt(f, i);
                if (faces.contains(f)) {
                    inside[edge]++;
                } else {
                    outside[edge] = true;
                }
            }
        }
        boolean neighbours = false;
        for (int f : faces) {
            Face face = mesh.faces().get(f);
            for (int i = 0; i < face.size(); i++) {
                int edge = mesh.edgeAt(f, i);
                if (inside[edge] == 1) {
                    Border border = new Border(f, i, face.vertices()[i], face.vertexAfter(i));
                    borders.add(border);
                    leaving.put(border.from(), border);
                    arriving.put(border.to(), border);
                    neighbours |= outside[edge];
                }
            }
        }
        hasNeighbours = neighbours;
    }

    /** The vertices on the line around the region. */
    Set<Integer> borderVertices() {
        Set<Integer> vertices = new HashSet<>(leaving.keySet());
        vertices.addAll(arriving.keySet());
        return vertices;
    }

    /** The borders in order, if they are a single closed line. */
    Optional<List<Border>> loop() {
        if (borders.isEmpty()) {
            return Optional.empty();
        }
        List<Border> loop = new ArrayList<>();
        Border border = borders.getFirst();
        do {
            loop.add(border);
            border = leaving.get(border.to());
        } while (border != null && border != borders.getFirst() && loop.size() < borders.size());
        return border == borders.getFirst() && loop.size() == borders.size() ? Optional.of(loop) : Optional.empty();
    }

    /** Direction from the start to the end of a border, with length 1. */
    static Vector3f direction(PolygonMesh mesh, Border border) {
        return mesh.vertices().get(border.to()).subtract(mesh.vertices().get(border.from())).normalize();
    }
}
