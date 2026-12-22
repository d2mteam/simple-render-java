package com.simplerender.asset;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.math.Vector3f;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class PrimitiveMeshesTest {
    static Stream<MeshData> meshes() {
        return Stream.of(PrimitiveMeshes.plane(2), PrimitiveMeshes.cube(2), PrimitiveMeshes.sphere(1),
                PrimitiveMeshes.cylinder(1, 2), PrimitiveMeshes.torus(1, 0.3f));
    }

    @ParameterizedTest
    @MethodSource("meshes")
    void trianglesAreCounterClockwiseSeenFromTheSideOfTheNormal(MeshData mesh) {
        int[] indices = mesh.indices();
        for (int i = 0; i < indices.length; i += 3) {
            Vector3f a = at(mesh.positions(), indices[i]);
            Vector3f face = at(mesh.positions(), indices[i + 1]).subtract(a)
                    .cross(at(mesh.positions(), indices[i + 2]).subtract(a));
            if (face.length() < 1e-7f) {
                continue; // the triangles at a sphere's poles have no area
            }
            Vector3f normal = at(mesh.normals(), indices[i]).add(at(mesh.normals(), indices[i + 1]));
            assertTrue(face.dot(normal) > 0, "triangle " + i / 3);
        }
    }

    private static Vector3f at(float[] values, int index) {
        return new Vector3f(values[index * 3], values[index * 3 + 1], values[index * 3 + 2]);
    }
}
