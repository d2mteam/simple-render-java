package com.simplerender.asset.polygon;

import java.util.ArrayList;
import java.util.List;

/** Which faces are at each edge of a mesh. */
final class EdgeUses {
    /** A face that has an edge, and the corner of it where the edge starts. */
    record Use(int face, int corner) {
    }

    private final int[] start; // of the uses of every edge in the two lists below; one more at the end
    private final int[] faces;
    private final int[] corners;

    EdgeUses(PolygonMesh mesh) {
        start = new int[mesh.edges().size() + 1];
        for (int f = 0; f < mesh.faces().size(); f++) {
            for (int i = 0; i < mesh.faces().get(f).size(); i++) {
                start[mesh.edgeAt(f, i) + 1]++;
            }
        }
        for (int e = 1; e < start.length; e++) {
            start[e] += start[e - 1];
        }
        faces = new int[start[start.length - 1]];
        corners = new int[faces.length];
        int[] next = start.clone();
        for (int f = 0; f < mesh.faces().size(); f++) {
            for (int i = 0; i < mesh.faces().get(f).size(); i++) {
                int at = next[mesh.edgeAt(f, i)]++;
                faces[at] = f;
                corners[at] = i;
            }
        }
    }

    /** Most edges have two uses, those at the border of a sheet have one. */
    List<Use> get(int edge) {
        List<Use> uses = new ArrayList<>(2);
        for (int i = start[edge]; i < start[edge + 1]; i++) {
            uses.add(new Use(faces[i], corners[i]));
        }
        return uses;
    }

    int count(int edge) {
        return start[edge + 1] - start[edge];
    }
}
