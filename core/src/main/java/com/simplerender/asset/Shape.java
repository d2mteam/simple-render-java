package com.simplerender.asset;

import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.spline.Spline;
import com.simplerender.math.Vector3f;
import java.util.List;

/**
 * What the triangles of a {@link MeshData} were made from, and what is changed in Edit Mode instead of them: a
 * {@link PolygonMesh}, or a {@link Spline}. Immutable.
 */
public interface Shape {
    /** The triangles to draw. They remember this shape. */
    MeshData toMeshData();

    /** What can be selected: the polygons themselves, or the control points of a spline with the lines between them. */
    PolygonMesh cage();

    /** The same shape with the vertices of the {@link #cage} in other places. */
    Shape withVertices(List<Vector3f> moved);
}
