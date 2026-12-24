package com.simplerender.asset.polygon;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.math.Parallel;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ForkJoinPool;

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

    /** What is known about the faces alone. All meshes that only differ in where their vertices are share it. */
    private static final class Topology {
        private Edges edges;
        private MeshDataConverter.Corners corners;
        private Triangles triangles; // only if the faces are triangles: others may be cut in another way once moved
    }

    private final List<Vector3f> vertices;
    private final List<Face> faces;
    private final Topology topology;
    private Triangles triangles;

    public PolygonMesh(List<Vector3f> vertices, List<Face> faces) {
        this(vertices, List.copyOf(faces), new Topology());
    }

    private PolygonMesh(List<Vector3f> vertices, List<Face> faces, Topology topology) {
        this.vertices = List.copyOf(vertices);
        this.faces = faces;
        this.topology = topology;
        this.triangles = topology.triangles;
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
        return new PolygonMesh(moved, faces, topology);
    }

    /** As {@link #withVertices}, but the UVs of the faces may differ too, though not which of them have any. */
    PolygonMesh with(List<Vector3f> moved, List<Face> sameFaces) {
        return new PolygonMesh(moved, List.copyOf(sameFaces), topology);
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
        topology.edges = new Edges(List.copyOf(all), ofFace);
        return this;
    }

    private Edges findEdges() {
        Edges edges = topology.edges;
        if (edges == null) {
            edges = findEdges(vertices.size(), faces);
            topology.edges = edges;
        }
        return edges;
    }

    /** Numbers the edges in the order in which the faces have them. */
    private static Edges findEdges(int vertexCount, List<Face> faces) {
        int[] uses = new int[vertexCount]; // how many corners are at each vertex
        for (Face face : faces) {
            for (int vertex : face.vertices()) {
                uses[vertex]++;
            }
        }
        // Each edge is found again at that end where fewer corners are. So even if thousands of edges meet at one
        // vertex, there are only a few to look through.
        int[] newest = new int[vertexCount]; // the edge last put at a vertex, plus 1; 0 if there is none
        int[] previous = new int[Arrays.stream(uses).sum()]; // the edge put at the same vertex before, likewise
        List<Edge> all = new ArrayList<>();
        int[][] ofFace = new int[faces.size()][];
        for (int f = 0; f < ofFace.length; f++) {
            Face face = faces.get(f);
            ofFace[f] = new int[face.size()];
            for (int i = 0; i < face.size(); i++) {
                Edge edge = Edge.between(face.vertices()[i], face.vertexAfter(i));
                int end = uses[edge.a()] <= uses[edge.b()] ? edge.a() : edge.b();
                int found = newest[end];
                while (found != 0 && !all.get(found - 1).equals(edge)) {
                    found = previous[found - 1];
                }
                if (found == 0) {
                    all.add(edge);
                    found = all.size();
                    previous[found - 1] = newest[end];
                    newest[end] = found;
                }
                ofFace[f][i] = found - 1;
            }
        }
        return new Edges(List.copyOf(all), ofFace);
    }

    /**
     * Works out in the background what is needed as soon as something is clicked or moved. It also makes the
     * triangles once, for nothing: Java runs code slowly until it has been used a while.
     */
    public void prepare() {
        ForkJoinPool.commonPool().execute(this::toMeshData);
    }

    /** What the {@link MeshDataConverter} knows about the faces. */
    MeshDataConverter.Corners corners() {
        MeshDataConverter.Corners corners = topology.corners;
        if (corners == null) {
            corners = MeshDataConverter.corners(this);
            topology.corners = corners;
        }
        return corners;
    }

    public Triangles triangles() {
        Triangles all = triangles;
        if (all == null) {
            all = findTriangles();
            triangles = all;
            if (all.faces().length == faces.size()) {
                topology.triangles = all;
            }
        }
        return all;
    }

    private Triangles findTriangles() {
        int[] first = MeshDataConverter.firstCorners(faces);
        int count = first[faces.size()] - 2 * faces.size(); // each face makes two less than it has corners
        int[] cut = new int[count * 3];
        int[] ofFace = new int[count];
        Parallel.inParts(faces.size(), (from, to) -> {
            EarClipper clipper = new EarClipper();
            for (int f = from; f < to; f++) {
                int[] ofThis = cut(faces.get(f), clipper);
                System.arraycopy(ofThis, 0, cut, (first[f] - 2 * f) * 3, ofThis.length);
                Arrays.fill(ofFace, first[f] - 2 * f, first[f + 1] - 2 * (f + 1), f);
            }
        });
        return new Triangles(cut, ofFace);
    }

    private int[] cut(Face face, EarClipper clipper) {
        float[] points = new float[face.size() * 3];
        for (int i = 0; i < face.size(); i++) {
            Vector3f point = corner(face, i);
            points[i * 3] = point.x();
            points[i * 3 + 1] = point.y();
            points[i * 3 + 2] = point.z();
        }
        int[] cut = new int[(face.size() - 2) * 3];
        clipper.triangulate(points, face.size(), cut);
        return cut;
    }
}
