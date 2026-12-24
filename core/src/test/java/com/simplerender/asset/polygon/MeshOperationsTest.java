package com.simplerender.asset.polygon;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A solid stays closed, looks outwards and has the right volume, whatever is done to it. */
class MeshOperationsTest {
    private static final int TOP = 4; // of the cube's faces
    private static final PolygonMesh CUBE = PolygonMesh.of(PrimitiveMeshes.cube(1));

    @Test
    void extrudePullsOutFaces() {
        Edited<PolygonMesh> top = MeshOperations.extrude(CUBE, faces(TOP)).orElseThrow();
        PolygonMesh tower = moved(top, new Vector3f(0, 1, 0));
        assertEquals(12, tower.vertices().size());
        assertEquals(10, tower.faces().size());
        assertSolid(2.0, tower);
        // The new walls go on with the image of the old ones: one image per unit.
        assertEquals(1.0f, uvHeight(tower.toMeshData()) / 2, 1e-4f);

        // A neighbouring side as well; the inner edge between the two is not doubled.
        Edited<PolygonMesh> both = MeshOperations.extrude(CUBE, faces(TOP, 0)).orElseThrow();
        assertEquals(14, both.shape().vertices().size());
        assertEquals(12, both.shape().faces().size());

        PolygonMesh plane = PolygonMesh.of(PrimitiveMeshes.plane(1));
        assertSolid(0.5, moved(MeshOperations.extrude(plane, MeshSelection.all(Kind.VERTEX, plane)).orElseThrow(),
                new Vector3f(0, 0.5f, 0)));

        PolygonMesh ball = PolygonMesh.of(PrimitiveMeshes.sphere(1));
        Set<Integer> upperHalf = new HashSet<>();
        for (int f = 0; f < ball.faces().size(); f++) {
            if (MeshOperations.average(List.of(ball.corner(ball.faces().get(f), 0),
                    ball.corner(ball.faces().get(f), 1), ball.corner(ball.faces().get(f), 2))).y() > 0) {
                upperHalf.add(f);
            }
        }
        double volume = volume(ball);
        double circle = Math.PI; // the walls go straight up from the equator
        assertSolid(volume + circle, moved(MeshOperations.extrude(ball, new MeshSelection(Kind.FACE, upperHalf))
                .orElseThrow(), new Vector3f(0, 1, 0)), 0.01);
    }

    @Test
    void extrudesTheEdgeOfASheet() {
        PolygonMesh plane = PolygonMesh.of(PrimitiveMeshes.plane(2));
        Edited<PolygonMesh> edge =
                MeshOperations.extrude(plane, new MeshSelection(Kind.EDGE, Set.of(1))).orElseThrow(); // x = 1
        PolygonMesh longer = moved(edge, new Vector3f(1, 0, 0));
        assertEquals(2, longer.faces().size());
        assertEquals(new Vector3f(0, 2, 0), longer.area(longer.faces().get(1))); // it looks up as well
    }

    @Test
    void insetKeepsTheImageInPlace() {
        Edited<PolygonMesh> inset = Inset.of(CUBE, faces(TOP)).orElseThrow().at(0.25f);
        assertSolid(1.0, inset.shape());
        Face inner = inset.shape().faces().get(TOP);
        assertEquals(0.25f, inset.shape().area(inner).length(), 1e-5f);
        assertArrayEquals(new float[] { 0.25f, 0.75f }, new float[] { inner.uvs()[0], inner.uvs()[1] }, 1e-5f);

        // Two sides of the cube together: the ring goes around both, and the edge between them only gets shorter.
        PolygonMesh folded = Inset.of(CUBE, faces(TOP, 0)).orElseThrow().at(0.25f).shape();
        assertSolid(1.0, folded);
        assertEquals(0.5f * 0.75f, folded.area(folded.faces().get(TOP)).length(), 1e-5f);
    }

    @Test
    void fillsTheHoleLeftByADeletedFace() {
        for (Kind kind : Kind.values()) {
            PolygonMesh open = MeshOperations.delete(CUBE, faces(TOP)).shape();
            assertEquals(5, open.faces().size());
            List<Integer> rim = new ArrayList<>();
            for (int v = 0; v < open.vertices().size(); v++) {
                if (open.vertices().get(v).y() > 0) {
                    rim.add(v);
                }
            }
            MeshSelection selection = new MeshSelection(Kind.VERTEX, new HashSet<>(rim));
            assertSolid(1.0, MeshOperations.fill(open, kind == Kind.EDGE ? selection.to(kind, open) : selection)
                    .orElseThrow().shape());
        }
        // Two triangles become a square again.
        PolygonMesh triangles = withoutPolygons(PrimitiveMeshes.cube(1));
        assertEquals(12, triangles.faces().size());
        PolygonMesh merged = MeshOperations.fill(triangles, faces(0, 1)).orElseThrow().shape();
        assertEquals(11, merged.faces().size());
        assertSolid(1.0, merged);
    }

    @Test
    void trianglesFromAFileKeepTheirShading() {
        for (MeshData original : List.of(PrimitiveMeshes.cube(1), PrimitiveMeshes.cylinder(1, 2),
                PrimitiveMeshes.torus(1, 0.3f))) {
            PolygonMesh welded = withoutPolygons(original);
            assertEquals(PolygonMesh.of(original).vertices().size(), welded.vertices().size());
            MeshData again = welded.toMeshData();
            // Average brightness under a light from the side depends on every normal.
            assertEquals(shine(original), shine(again), 1e-3);
            assertEquals(original.vertexCount(), again.vertexCount());
        }
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private static MeshSelection faces(Integer... faces) {
        return new MeshSelection(Kind.FACE, Set.of(faces));
    }

    private static PolygonMesh moved(Edited<PolygonMesh> result, Vector3f way) {
        List<Vector3f> vertices = new ArrayList<>(result.shape().vertices());
        result.selection().vertices(result.shape()).forEach(v -> vertices.set(v, vertices.get(v).add(way)));
        return result.shape().withVertices(vertices);
    }

    private static PolygonMesh withoutPolygons(MeshData mesh) {
        return PolygonMesh.of(new MeshData(mesh.positions(), mesh.normals(), mesh.texCoords0(), mesh.indices()));
    }

    private static void assertSolid(double volume, PolygonMesh mesh) {
        assertSolid(volume, mesh, 1e-4);
    }

    /** Every edge has two faces that run along it in opposite directions, and the faces enclose the volume. */
    private static void assertSolid(double volume, PolygonMesh mesh, double tolerance) {
        Set<List<Integer>> directions = new HashSet<>();
        for (Face face : mesh.faces()) {
            for (int i = 0; i < face.size(); i++) {
                assertTrue(directions.add(List.of(face.vertices()[i], face.vertexAfter(i))), "an edge is used twice");
            }
        }
        directions.forEach(way -> assertTrue(directions.contains(way.reversed()), "an edge is open"));
        assertEquals(volume, volume(mesh), tolerance);
    }

    private static double volume(PolygonMesh mesh) {
        double sum = 0;
        PolygonMesh.Triangles triangles = mesh.triangles();
        for (int t = 0; t < triangles.faces().length; t++) {
            Face face = mesh.faces().get(triangles.faces()[t]);
            Vector3f a = mesh.corner(face, triangles.corners()[t * 3]);
            Vector3f b = mesh.corner(face, triangles.corners()[t * 3 + 1]);
            Vector3f c = mesh.corner(face, triangles.corners()[t * 3 + 2]);
            sum += a.dot(b.cross(c)) / 6;
        }
        return sum;
    }

    private static float uvHeight(MeshData mesh) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int i = 1; i < mesh.texCoords0().length; i += 2) {
            min = Math.min(min, mesh.texCoords0()[i]);
            max = Math.max(max, mesh.texCoords0()[i]);
        }
        return max - min;
    }

    private static double shine(MeshData mesh) {
        Vector3f light = new Vector3f(0.5f, 0.7f, 0.3f).normalize();
        double sum = 0;
        for (int index : mesh.indices()) {
            Vector3f normal = new Vector3f(mesh.normals()[index * 3], mesh.normals()[index * 3 + 1],
                    mesh.normals()[index * 3 + 2]);
            sum += Math.max(normal.dot(light), 0);
        }
        return sum / mesh.indices().length;
    }
}
