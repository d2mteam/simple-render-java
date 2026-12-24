package com.simplerender.asset.polygon;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;

/**
 * Polygons with live modifiers, like Blender's: what is edited is the simple {@code base}, what is drawn is the base
 * mirrored and then smoothed by subdivision. Immutable.
 *
 * <p>A mesh without any modifier is kept as the plain {@link PolygonMesh}, see {@link #simplified}.
 *
 * @param mirrorX     whether the base is reflected at the plane through the origin that is square to the X axis
 * @param subdivision how often every face is split and smoothed, 0 to {@value #MAX_SUBDIVISION}; less is done if
 *                    there would be too many faces
 */
public record ModifiedMesh(PolygonMesh base, boolean mirrorX, boolean mirrorY, boolean mirrorZ,
        int subdivision) implements Shape {
    public static final int MAX_SUBDIVISION = 4;
    /** With more triangles to edit, nothing could follow the mouse. */
    public static final int MAX_TRIANGLES = 200_000;
    private static final int MAX_FACES = 200_000; // of the result of a subdivision

    public ModifiedMesh {
        subdivision = Math.clamp(subdivision, 0, MAX_SUBDIVISION);
    }

    /** The polygons without any modifier, to add some. */
    public static ModifiedMesh of(PolygonMesh base) {
        return new ModifiedMesh(base, false, false, false, 0);
    }

    /** How many triangles the user edits: of the base, if the mesh has modifiers. */
    public static int editedTriangles(MeshData mesh) {
        return mesh.shape() instanceof ModifiedMesh modified
                ? modified.base.faces().stream().mapToInt(face -> face.size() - 2).sum()
                : mesh.indexBuffer().limit() / 3;
    }

    /** This, or without any modifier, just the base. */
    public Shape simplified() {
        return mirrorX || mirrorY || mirrorZ || subdivision > 0 ? this : base;
    }

    /** Whether the base is mirrored across an axis: 0 for X, 1 for Y, 2 for Z. */
    public boolean mirrors(int axis) {
        return axis == 0 ? mirrorX : axis == 1 ? mirrorY : mirrorZ;
    }

    /**
     * Switching a mirror on cuts away what lies on the negative side, if the base lies on both sides. Switching it
     * off keeps what is seen: the base is mirrored for good.
     */
    public ModifiedMesh withMirror(int axis, boolean on) {
        if (on == mirrors(axis)) {
            return this;
        }
        PolygonMesh changed = on ? Mirroring.positiveHalf(base, axis) : Mirroring.mirrored(base, axis);
        return new ModifiedMesh(changed, axis == 0 ? on : mirrorX, axis == 1 ? on : mirrorY,
                axis == 2 ? on : mirrorZ, subdivision);
    }

    public ModifiedMesh withSubdivision(int level) {
        return level == subdivision ? this : new ModifiedMesh(base, mirrorX, mirrorY, mirrorZ, level);
    }

    /** The same modifiers on another base. */
    public ModifiedMesh withBase(PolygonMesh changed) {
        return new ModifiedMesh(changed, mirrorX, mirrorY, mirrorZ, subdivision);
    }

    /** The subdivision that is really made. */
    public int usedSubdivision() {
        long corners = base.faces().stream().mapToLong(Face::size).sum();
        for (int axis = 0; axis < 3; axis++) {
            corners *= mirrors(axis) ? 2 : 1;
        }
        int level = subdivision; // the first level makes a face for every corner, each further one four of a face
        while (level > 0 && corners << 2 * (level - 1) > MAX_FACES) {
            level--;
        }
        return level;
    }

    /** The polygons that are drawn. */
    public PolygonMesh applied() {
        PolygonMesh mesh = base;
        for (int axis = 0; axis < 3; axis++) {
            if (mirrors(axis)) {
                mesh = Mirroring.mirrored(mesh, axis);
            }
        }
        return Subdivision.subdivided(mesh, usedSubdivision());
    }

    /** For each reflected copy of the base that the mirrors make, the matrix from the base to it (column-major). */
    public List<float[]> reflections() {
        List<float[]> matrices = new ArrayList<>(List.of(Matrix4f.identity()));
        for (int axis = 0; axis < 3; axis++) {
            if (!mirrors(axis)) {
                continue;
            }
            for (float[] matrix : List.copyOf(matrices)) {
                float[] reflected = matrix.clone();
                reflected[axis * 5] = -reflected[axis * 5];
                matrices.add(reflected);
            }
        }
        return matrices.subList(1, matrices.size());
    }

    // ---- Shape ------------------------------------------------------------------------------

    @Override
    public MeshData toMeshData() {
        return applied().toMeshData(this);
    }

    @Override
    public PolygonMesh cage() {
        return base;
    }

    /** Vertices on a mirror plane stay on it, and the others do not cross it. */
    @Override
    public ModifiedMesh withVertices(List<Vector3f> moved) {
        List<Vector3f> vertices = moved;
        for (int axis = 0; axis < 3; axis++) {
            if (mirrors(axis)) {
                vertices = Mirroring.clipped(base, vertices, axis);
            }
        }
        return withBase(base.withVertices(vertices));
    }
}
