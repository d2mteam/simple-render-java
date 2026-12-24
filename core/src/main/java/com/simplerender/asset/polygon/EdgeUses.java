package com.simplerender.asset.polygon;

import java.util.ArrayList;
import java.util.List;

/** Which faces are at each edge of a mesh. */
final class EdgeUses {
    /** A face that has an edge, and the corner of it where the edge starts. */
    record Use(int face, int corner) {
    }

    private EdgeUses() {
    }

    /** For every edge, its uses. Most have two, the border of a sheet has one. */
    static List<List<Use>> of(PolygonMesh mesh) {
        List<List<Use>> uses = new ArrayList<>(mesh.edges().size());
        for (int e = 0; e < mesh.edges().size(); e++) {
            uses.add(new ArrayList<>(2));
        }
        for (int f = 0; f < mesh.faces().size(); f++) {
            for (int i = 0; i < mesh.faces().get(f).size(); i++) {
                uses.get(mesh.edgeAt(f, i)).add(new Use(f, i));
            }
        }
        return uses;
    }
}
