package com.simplerender.asset.polygon;

import java.util.BitSet;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The selected vertices, edges or faces of a {@link PolygonMesh}. Immutable. Only valid for the mesh it was made
 * for: after a change that adds or removes something, the numbers mean other parts.
 *
 * @param elements numbers of vertices, edges or faces, depending on {@code kind}
 */
public record MeshSelection(Kind kind, Set<Integer> elements) {
    /** What is selected with a click. */
    public enum Kind {
        VERTEX, EDGE, FACE
    }

    public MeshSelection {
        elements = elements instanceof ElementSet ? elements : new ElementSet(elements);
    }

    public static MeshSelection none(Kind kind) {
        return new MeshSelection(kind, Set.of());
    }

    public static MeshSelection all(Kind kind, PolygonMesh mesh) {
        BitSet all = new BitSet();
        all.set(0, count(kind, mesh));
        return new MeshSelection(kind, new ElementSet(all));
    }

    /** How many vertices, edges or faces a mesh has. */
    public static int count(Kind kind, PolygonMesh mesh) {
        return switch (kind) {
            case VERTEX -> mesh.vertices().size();
            case EDGE -> mesh.edges().size();
            case FACE -> mesh.faces().size();
        };
    }

    public boolean isEmpty() {
        return elements.isEmpty();
    }

    public MeshSelection with(Collection<Integer> more) {
        Set<Integer> all = new HashSet<>(elements);
        all.addAll(more);
        return new MeshSelection(kind, all);
    }

    public MeshSelection without(Collection<Integer> fewer) {
        Set<Integer> rest = new HashSet<>(elements);
        rest.removeAll(fewer);
        return new MeshSelection(kind, rest);
    }

    /** The same parts of the mesh as another kind: only what is selected completely, so an edge has no faces. */
    public MeshSelection to(Kind other, PolygonMesh mesh) {
        return new MeshSelection(other, switch (other) {
            case VERTEX -> vertices(mesh);
            case EDGE -> edges(mesh);
            case FACE -> faces(mesh);
        });
    }

    /** The selected vertices, or those of the selected edges or faces. */
    public Set<Integer> vertices(PolygonMesh mesh) {
        if (kind == Kind.VERTEX) {
            return elements;
        }
        BitSet vertices = new BitSet();
        for (int element : elements) {
            if (kind == Kind.EDGE) {
                Edge edge = mesh.edges().get(element);
                vertices.set(edge.a());
                vertices.set(edge.b());
            } else {
                for (int vertex : mesh.faces().get(element).vertices()) {
                    vertices.set(vertex);
                }
            }
        }
        return new ElementSet(vertices);
    }

    /** The selected edges, those between selected vertices, or those around the selected faces. */
    public Set<Integer> edges(PolygonMesh mesh) {
        if (kind == Kind.EDGE) {
            return elements;
        }
        BitSet edges = new BitSet();
        if (kind == Kind.FACE) {
            for (int face : elements) {
                for (int i = 0; i < mesh.faces().get(face).size(); i++) {
                    edges.set(mesh.edgeAt(face, i));
                }
            }
            return new ElementSet(edges);
        }
        List<Edge> all = mesh.edges();
        for (int i = 0; i < all.size(); i++) {
            if (elements.contains(all.get(i).a()) && elements.contains(all.get(i).b())) {
                edges.set(i);
            }
        }
        return new ElementSet(edges);
    }

    /** The selected faces, or those with all of their vertices or edges selected. */
    public Set<Integer> faces(PolygonMesh mesh) {
        if (kind == Kind.FACE || elements.isEmpty()) {
            return kind == Kind.FACE ? elements : Set.of();
        }
        BitSet faces = new BitSet();
        for (int f = 0; f < mesh.faces().size(); f++) {
            Face face = mesh.faces().get(f);
            boolean whole = true;
            for (int i = 0; i < face.size() && whole; i++) {
                whole = elements.contains(kind == Kind.VERTEX ? face.vertices()[i] : mesh.edgeAt(f, i));
            }
            if (whole) {
                faces.set(f);
            }
        }
        return new ElementSet(faces);
    }
}
