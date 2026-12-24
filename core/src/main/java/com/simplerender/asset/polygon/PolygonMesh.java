package com.simplerender.asset.polygon;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shape of a mesh, for editing: vertices that are shared by the faces around them, and faces with any number
 * of corners. A {@link MeshData} has only triangles, and a vertex for every face that needs another normal or UV.
 *
 * <p>Immutable: {@link MeshOperations} makes changed copies. Every vertex belongs to at least one face. Edges and
 * triangles are worked out when first asked for; if two threads ask at the same time, both do it, with the same
 * result.
 */
public final class PolygonMesh implements Shape {
    /**
     * The edges of a list of faces.
     *
     * @param ofFace for every face the numbers of its edges; the first goes from corner 0 to corner 1
     */
    private record Edges(List<Edge> all, int[][] ofFace) {
    }

    /**
     * The faces cut into triangles.
     *
     * @param corners three for each triangle, counted from 0 within its face
     * @param faces   the face each triangle is a part of
     */
    public record Triangles(int[] corners, int[] faces) {
    }

    private final List<Vector3f> vertices;
    private final List<Face> faces;
    private Edges edges;
    private Triangles triangles;

    public PolygonMesh(List<Vector3f> vertices, List<Face> faces) {
        this.vertices = List.copyOf(vertices);
        this.faces = List.copyOf(faces);
    }

    /** The polygons that a mesh was made from; for any other mesh, its triangles. */
    public static PolygonMesh of(MeshData mesh) {
        return switch (mesh.shape()) {
            case PolygonMesh polygons -> polygons;
            case ModifiedMesh modified -> modified.applied();
            case null, default -> MeshDataConverter.toPolygons(mesh);
        };
    }

    @Override
    public MeshData toMeshData() {
        return toMeshData(this);
    }

    /** @param shape what the triangles remember, if this mesh was itself only made from something else */
    public MeshData toMeshData(Shape shape) {
        return MeshDataConverter.toTriangles(this, shape);
    }

    @Override
    public PolygonMesh cage() {
        return this;
    }

    public List<Vector3f> vertices() {
        return vertices;
    }

    public List<Face> faces() {
        return faces;
    }

    @Override
    public PolygonMesh withVertices(List<Vector3f> moved) {
        PolygonMesh mesh = new PolygonMesh(moved, faces);
        mesh.edges = edges;
        return mesh;
    }

    /** Position of a corner of a face. */
    public Vector3f corner(Face face, int corner) {
        return vertices.get(face.vertices()[corner]);
    }

    /** Points to the front of a face and is as long as the face is large. */
    public Vector3f area(Face face) {
        Vector3f first = corner(face, 0);
        Vector3f sum = Vector3f.ZERO;
        for (int i = 1; i + 1 < face.size(); i++) {
            sum = sum.add(corner(face, i).subtract(first).cross(corner(face, i + 1).subtract(first)));
        }
        return sum.scale(0.5f);
    }

    // ---- Edges and triangles ----------------------------------------------------------------

    public List<Edge> edges() {
        return findEdges().all;
    }

    /** The number of the edge from a corner of a face to the next one. */
    public int edgeAt(int face, int corner) {
        return findEdges().ofFace[face][corner];
    }

    /** For a mesh whose maker already knows its edges, numbered as {@link #edges} and {@link #edgeAt} give them. */
    PolygonMesh withEdges(List<Edge> all, int[][] ofFace) {
        edges = new Edges(List.copyOf(all), ofFace);
        return this;
    }

    private Edges findEdges() {
        if (edges == null) {
            Map<Edge, Integer> numbers = new HashMap<>();
            List<Edge> all = new ArrayList<>();
            int[][] ofFace = new int[faces.size()][];
            for (int f = 0; f < ofFace.length; f++) {
                Face face = faces.get(f);
                ofFace[f] = new int[face.size()];
                for (int i = 0; i < face.size(); i++) {
                    Edge edge = Edge.between(face.vertices()[i], face.vertexAfter(i));
                    Integer number = numbers.putIfAbsent(edge, all.size());
                    if (number == null) {
                        number = all.size();
                        all.add(edge);
                    }
                    ofFace[f][i] = number;
                }
            }
            edges = new Edges(List.copyOf(all), ofFace);
        }
        return edges;
    }

    public Triangles triangles() {
        if (triangles == null) {
            int count = faces.stream().mapToInt(face -> face.size() - 2).sum();
            int[] corners = new int[count * 3];
            int[] ofFace = new int[count];
            EarClipper clipper = new EarClipper();
            int written = 0;
            for (int f = 0; f < faces.size(); f++) {
                Face face = faces.get(f);
                float[] points = new float[face.size() * 3];
                for (int i = 0; i < face.size(); i++) {
                    Vector3f point = corner(face, i);
                    points[i * 3] = point.x();
                    points[i * 3 + 1] = point.y();
                    points[i * 3 + 2] = point.z();
                }
                int[] cut = new int[(face.size() - 2) * 3];
                clipper.triangulate(points, face.size(), cut);
                System.arraycopy(cut, 0, corners, written * 3, cut.length);
                for (int t = 0; t < cut.length / 3; t++) {
                    ofFace[written++] = f;
                }
            }
            triangles = new Triangles(corners, ofFace);
        }
        return triangles;
    }
}
