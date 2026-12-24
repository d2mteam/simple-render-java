package com.simplerender.asset.polygon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ModifiedMeshTest {
    private static final PolygonMesh CUBE = PolygonMesh.of(PrimitiveMeshes.cube(1));

    @Test
    void subdivisionRoundsACubeAndKeepsTheOutlineOfASheet() {
        double before = 1.0;
        for (int level = 1; level <= 3; level++) {
            PolygonMesh round = ModifiedMesh.of(CUBE).withSubdivision(level).applied();
            assertEquals(6 << 2 * level, round.faces().size());
            double volume = closedVolume(round);
            assertTrue(volume < before);
            before = volume;
        }
        assertEquals(0.3331, before, 1e-4); // it goes on towards about 0.3275

        PolygonMesh sheet = PolygonMesh.of(PrimitiveMeshes.plane(1));
        PolygonMesh finer = ModifiedMesh.of(sheet).withSubdivision(3).applied();
        assertTrue(finer.vertices().containsAll(sheet.vertices()));
        assertEquals(1.0, finer.faces().stream().mapToDouble(face -> finer.area(face).length()).sum(), 1e-4);
    }

    @Test
    void mirrorsMakeAWholeFromAPart() {
        // Switching a mirror on cuts the cube in half; the halves together are the cube again.
        ModifiedMesh half = ModifiedMesh.of(CUBE).withMirror(0, true);
        assertTrue(half.base().vertices().stream().allMatch(v -> v.x() >= 0));
        assertEquals(1.0, closedVolume(half.applied()), 1e-5);
        assertEquals(1.0, closedVolume(half.withMirror(2, true).applied()), 1e-5);
        assertEquals(1.0, closedVolume(half.withMirror(0, false).base()), 1e-5);

        // In Edit Mode no vertex leaves the plane or crosses it.
        List<Vector3f> moved = half.base().vertices().stream().map(v -> v.add(new Vector3f(-0.7f, 0, 0))).toList();
        assertTrue(half.withVertices(moved).base().vertices().stream().allMatch(v -> v.x() == 0));

        // A concave face that the plane crosses twice comes apart.
        PolygonMesh notched = new PolygonMesh(List.of(new Vector3f(-1, 0, 0), new Vector3f(1, 0, 0),
                new Vector3f(1, 1, 0), new Vector3f(-0.5f, 1, 0), new Vector3f(-0.5f, 2, 0), new Vector3f(1, 2, 0),
                new Vector3f(1, 3, 0), new Vector3f(-1, 3, 0)), List.of(Face.flat(0, 1, 2, 3, 4, 5, 6, 7)));
        PolygonMesh cut = ModifiedMesh.of(notched).withMirror(0, true).base();
        assertEquals(2, cut.faces().size());
    }

    /** The volume of a mesh in which every edge joins two faces that run along it in opposite directions. */
    private static double closedVolume(PolygonMesh mesh) {
        Set<List<Integer>> ways = new HashSet<>();
        double volume = 0;
        for (Face face : mesh.faces()) {
            for (int i = 0; i < face.size(); i++) {
                assertTrue(ways.add(List.of(face.vertices()[i], face.vertexAfter(i))));
            }
            for (int i = 1; i + 1 < face.size(); i++) {
                volume += mesh.corner(face, 0).dot(mesh.corner(face, i).cross(mesh.corner(face, i + 1))) / 6;
            }
        }
        assertTrue(ways.stream().allMatch(way -> ways.contains(List.of(way.get(1), way.get(0)))));
        return volume;
    }
}
