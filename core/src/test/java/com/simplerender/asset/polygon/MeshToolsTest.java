package com.simplerender.asset.polygon;

import static com.simplerender.asset.polygon.MeshOperationsTest.assertSolid;
import static com.simplerender.asset.polygon.MeshOperationsTest.volume;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Loop cut, bevel and the smaller tools keep solids closed, whatever they meet. */
class MeshToolsTest {
    private static final PolygonMesh CUBE = PolygonMesh.of(PrimitiveMeshes.cube(1));

    @Test
    void loopCutGoesAroundAndSlides() {
        Edited<PolygonMesh> cut = LoopCut.of(CUBE, 0).orElseThrow().at(2, 0);
        assertEquals(16, cut.shape().vertices().size());
        assertEquals(14, cut.shape().faces().size());
        assertEquals(8, cut.selection().elements().size());
        assertSolid(1.0, cut.shape());
        assertSolid(1.0, LoopCut.of(CUBE, 0).orElseThrow().at(1, 1).shape());
        assertEquals(12, MeshLoops.edgeLoop(cut.shape(), cut.selection().elements().iterator().next()).size() * 3);

        // Next to a face that is not a quad the walk ends, and that face gets the new vertex as a corner.
        PolygonMesh open = MeshOperations.fill(CUBE, new MeshSelection(Kind.FACE, Set.of(0, 4))).orElseThrow().shape();
        Face bent = open.faces().getLast();
        assertEquals(6, bent.size());
        int quadEdge = IntStream.range(0, open.edges().size())
                .filter(e -> LoopCut.of(open, e).isPresent()).findFirst().orElseThrow();
        assertSolid(1.0, LoopCut.of(open, quadEdge).orElseThrow().at(1, 0.5f).shape());
    }

    @Test
    void bevelStaysSolid() {
        assertSolid(0.98, bevel(CUBE, Set.of(0), 0.2f, 1));
        assertSolid(0.802667, bevel(CUBE, all(CUBE), 0.2f, 1));

        // Loop cuts give edges that end at vertices with four edges, also in the middle of flat faces.
        PolygonMesh cut = LoopCut.of(CUBE, 0).orElseThrow().at(2, 0.3f).shape();
        List<PolygonMesh> meshes = List.of(CUBE, cut, lShape(),
                PolygonMesh.of(PrimitiveMeshes.cylinder(0.5f, 1)), PolygonMesh.of(PrimitiveMeshes.torus(1, 0.3f)));
        Random random = new Random(1);
        for (PolygonMesh mesh : meshes) {
            for (int round = 0; round < (mesh.faces().size() > 1000 ? 2 : 40); round++) {
                int oneIn = 1 + round % 5;
                Set<Integer> edges = all(mesh).stream().filter(e -> random.nextInt(oneIn) == 0)
                        .collect(Collectors.toSet());
                Bevel.of(mesh, new MeshSelection(Kind.EDGE, edges)).ifPresent(bevel -> {
                    PolygonMesh result = bevel.at(bevel.maxWidth() * 0.5f, 1 + random.nextInt(5)).shape();
                    assertSolid(volume(mesh), result, 0.4 * volume(mesh));
                    for (Face face : result.faces()) {
                        assertTrue(result.area(face).length() > 1e-9, "a face without area");
                    }
                });
            }
        }

        // Next to a hole, the border stays one line around it.
        PolygonMesh open = MeshOperations.delete(CUBE, new MeshSelection(Kind.FACE, Set.of(4))).shape();
        for (int segments : new int[] { 1, 4 }) {
            assertEquals(1, borders(bevel(open, all(open), 0.2f, segments)));
        }
    }

    @Test
    void bevelRoundsCorners() {
        for (int segments : new int[] { 2, 4, 5 }) {
            PolygonMesh round = bevel(CUBE, all(CUBE), 0.25f, segments);
            for (Vector3f vertex : round.vertices()) {
                // Every vertex of a cube with round edges has the same distance from the box inside it.
                Vector3f inner = new Vector3f(Math.clamp(vertex.x(), -0.25f, 0.25f),
                        Math.clamp(vertex.y(), -0.25f, 0.25f), Math.clamp(vertex.z(), -0.25f, 0.25f));
                assertEquals(0.25, vertex.subtract(inner).length(), 0.005);
            }
        }
    }

    /** While the mouse moves, the tools only move the vertices of their last result. */
    @Test
    void goingOnIsTheSameAsStartingAnew() {
        MeshSelection edges = new MeshSelection(Kind.EDGE, Set.of(0, 3, 4));
        Bevel bevel = Bevel.of(CUBE, edges).orElseThrow();
        bevel.at(0.1f, 2).shape().toMeshData();
        assertSameResult(Bevel.of(CUBE, edges).orElseThrow().at(0.2f, 2), bevel.at(0.2f, 2));

        MeshSelection face = new MeshSelection(Kind.FACE, Set.of(4));
        Inset inset = Inset.of(CUBE, face).orElseThrow();
        inset.at(0.1f).shape().toMeshData();
        assertSameResult(Inset.of(CUBE, face).orElseThrow().at(0.2f), inset.at(0.2f));

        LoopCut cut = LoopCut.of(CUBE, 0).orElseThrow();
        cut.at(2, 0).shape().toMeshData();
        assertSameResult(LoopCut.of(CUBE, 0).orElseThrow().at(2, 0.3f), cut.at(2, 0.3f));
    }

    private static void assertSameResult(Edited<PolygonMesh> expected, Edited<PolygonMesh> actual) {
        assertEquals(expected.selection(), actual.selection());
        assertArrayEquals(expected.shape().toMeshData().interleaved(), actual.shape().toMeshData().interleaved());
        assertArrayEquals(expected.shape().toMeshData().indices(), actual.shape().toMeshData().indices());
    }

    @Test
    void subdivideMergeAndDuplicate() {
        Edited<PolygonMesh> fine =
                MeshOperations.subdivide(CUBE, new MeshSelection(Kind.FACE, Set.of(4))).orElseThrow();
        assertEquals(13, fine.shape().vertices().size());
        assertEquals(9, fine.shape().faces().size());
        assertSolid(1.0, fine.shape());

        // Merging the ends of an edge turns two sides of the cube into triangles.
        Edge edge = CUBE.edges().get(0);
        PolygonMesh merged = MeshOperations.mergeVertices(CUBE,
                new MeshSelection(Kind.VERTEX, Set.of(edge.a(), edge.b()))).orElseThrow().shape();
        assertEquals(7, merged.vertices().size());
        assertEquals(6, merged.faces().size());
        assertSolid(volume(merged), merged);

        Edited<PolygonMesh> copy =
                MeshOperations.duplicate(CUBE, MeshSelection.all(Kind.FACE, CUBE)).orElseThrow();
        assertEquals(16, copy.shape().vertices().size());
        assertSolid(2.0, copy.shape());
        assertEquals(8, MeshLoops.linked(copy.shape(), 0).size());
    }

    private static Set<Integer> all(PolygonMesh mesh) {
        return MeshSelection.all(Kind.EDGE, mesh).elements();
    }

    private static PolygonMesh bevel(PolygonMesh mesh, Set<Integer> edges, float width, int segments) {
        return Bevel.of(mesh, new MeshSelection(Kind.EDGE, edges)).orElseThrow().at(width, segments).shape();
    }

    /** How many closed lines the edges with only one face form. */
    private static int borders(PolygonMesh mesh) {
        Set<List<Integer>> ways = new HashSet<>();
        for (Face face : mesh.faces()) {
            for (int i = 0; i < face.size(); i++) {
                assertTrue(ways.add(List.of(face.vertices()[i], face.vertexAfter(i))), "an edge is used twice");
            }
        }
        Map<Integer, Integer> next = new HashMap<>();
        ways.stream().filter(way -> !ways.contains(way.reversed()))
                .forEach(way -> assertNull(next.put(way.get(0), way.get(1)), "two borders meet"));
        int count = 0;
        while (!next.isEmpty()) {
            for (Integer at = next.keySet().iterator().next(); at != null; at = next.remove(at)) {
                continue;
            }
            count++;
        }
        return count;
    }

    /** A solid with a concave edge. */
    private static PolygonMesh lShape() {
        float[][] outline = { { 0, 0 }, { 2, 0 }, { 2, 1 }, { 1, 1 }, { 1, 2 }, { 0, 2 } };
        List<Vector3f> vertices = new ArrayList<>();
        for (int z = 0; z < 2; z++) {
            for (float[] point : outline) {
                vertices.add(new Vector3f(point[0], point[1], z));
            }
        }
        List<Face> faces = new ArrayList<>(List.of(Face.flat(6, 7, 8, 9, 10, 11), Face.flat(5, 4, 3, 2, 1, 0)));
        for (int i = 0; i < 6; i++) {
            int next = (i + 1) % 6;
            faces.add(Face.flat(i, next, next + 6, i + 6));
        }
        return new PolygonMesh(vertices, faces);
    }
}
