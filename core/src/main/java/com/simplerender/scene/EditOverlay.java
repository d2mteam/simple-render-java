package com.simplerender.scene;

import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.PolygonMesh;

/**
 * The shape that is being edited and what is selected of it: its edges are drawn over the finished picture.
 *
 * @param mesh        the polygons, or the control points of a curve or patch with the lines between them
 * @param seeThrough  whether edges and vertices are drawn even where a surface hides them
 * @param modelMatrix from the space of the mesh to the world (column-major)
 */
public record EditOverlay(PolygonMesh mesh, MeshSelection selection, boolean seeThrough, float[] modelMatrix) {
}
