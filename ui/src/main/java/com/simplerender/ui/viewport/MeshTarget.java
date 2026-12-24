package com.simplerender.ui.viewport;

import com.simplerender.asset.Shape;
import com.simplerender.asset.polygon.Bevel;
import com.simplerender.asset.polygon.Edge;
import com.simplerender.asset.polygon.Edited;
import com.simplerender.asset.polygon.Inset;
import com.simplerender.asset.polygon.LoopCut;
import com.simplerender.asset.polygon.MeshOperations;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** The selected part of a shape, transformed in Edit Mode while the rest stays where it is. */
final class MeshTarget implements Transformation.Target {
    private final SceneObject original;
    private final Shape shape;
    private final PolygonMesh mesh; // the vertices that are moved, see Shape.cage
    private final MeshSelection selection;
    private final Function<Edited<?>, SceneObject> withShape;
    private final float[] toWorld;
    private final float[] toLocal;
    private final Vector3f center;
    private Inset inset; // made when it is first needed, like the two below
    private Bevel bevel;
    private LoopCut loopCut;

    /**
     * @param original  the object to go back to; for something that was just extruded, still without it
     * @param toWorld   matrix from the space of the shape to the world
     * @param shape     what to start from
     * @param selection what is moved
     * @param withShape makes the object with another shape
     */
    MeshTarget(SceneObject original, float[] toWorld, Shape shape, MeshSelection selection,
            Function<Edited<?>, SceneObject> withShape) {
        this.original = original;
        this.toWorld = toWorld;
        this.shape = shape;
        this.mesh = shape.cage();
        this.selection = selection;
        this.withShape = withShape;
        toLocal = Matrix4f.invert(toWorld);
        center = Matrix4f.transformPoint(toWorld, MeshOperations.average(
                selection.vertices(mesh).stream().map(mesh.vertices()::get).toList()));
    }

    @Override
    public Vector3f center() {
        return center;
    }

    @Override
    public List<SceneObject> originals() {
        return List.of(original);
    }

    /** The way the selected faces look on average, if there are any that do not cancel each other out. */
    Optional<Transformation.Axis> normal() {
        Vector3f sum = Vector3f.ZERO;
        float size = 0.0f;
        for (int face : selection.faces(mesh)) {
            Vector3f area = mesh.area(mesh.faces().get(face));
            sum = sum.add(area);
            size += area.length();
        }
        if (sum.length() < size * 0.01f || size == 0.0f) {
            return Optional.empty();
        }
        // Normals are transformed with the transposed inverse.
        Vector3f direction = new Vector3f(
                toLocal[0] * sum.x() + toLocal[1] * sum.y() + toLocal[2] * sum.z(),
                toLocal[4] * sum.x() + toLocal[5] * sum.y() + toLocal[6] * sum.z(),
                toLocal[8] * sum.x() + toLocal[9] * sum.y() + toLocal[10] * sum.z());
        return Optional.of(Transformation.Axis.normal(direction.normalize()));
    }

    @Override
    public List<SceneObject> moved(Vector3f delta) {
        Vector3f local = Matrix4f.transformDirection(toLocal, delta);
        return changed(vertex -> vertex.add(local));
    }

    @Override
    public List<SceneObject> rotated(float[] turn) {
        return changedInWorld(offset -> Matrix4f.transformDirection(turn, offset));
    }

    @Override
    public List<SceneObject> scaled(Vector3f axis, float factor) {
        return changedInWorld(offset -> axis == null ? offset.scale(factor)
                : offset.add(axis.scale((factor - 1.0f) * offset.dot(axis))));
    }

    @Override
    public List<SceneObject> inset(float width) {
        return List.of(withShape.apply(inset().at(width / Matrix4f.averageScale(toWorld))));
    }

    /** Not all of it, because faces without any size have no front and no back. */
    @Override
    public float maxInset() {
        return inset().maxWidth() * Matrix4f.averageScale(toWorld) * 0.99f;
    }

    private Inset inset() {
        if (inset == null) {
            inset = Inset.of(mesh, selection).orElseThrow();
        }
        return inset;
    }

    @Override
    public List<SceneObject> bevel(float width, int segments) {
        return List.of(withShape.apply(bevel().at(width / Matrix4f.averageScale(toWorld), segments)));
    }

    /** Not all of it, as for an inset. */
    @Override
    public float maxBevel() {
        return bevel().maxWidth() * Matrix4f.averageScale(toWorld) * 0.99f;
    }

    private Bevel bevel() {
        if (bevel == null) {
            bevel = Bevel.of(mesh, selection).orElseThrow();
        }
        return bevel;
    }

    /** For a loop cut, the one selected edge is where it starts. */
    @Override
    public List<SceneObject> loopCut(int cuts, float slide) {
        if (loopCut == null) {
            loopCut = LoopCut.of(mesh, selection.elements().iterator().next()).orElseThrow();
        }
        return List.of(withShape.apply(loopCut.at(cuts, slide)));
    }

    @Override
    public Vector3f slideWay() {
        Edge edge = mesh.edges().get(selection.elements().iterator().next());
        return Matrix4f.transformDirection(toWorld,
                mesh.vertices().get(edge.b()).subtract(mesh.vertices().get(edge.a())));
    }

    /** @param change gets the place of a vertex relative to the centre, in the world, and returns the new one */
    private List<SceneObject> changedInWorld(UnaryOperator<Vector3f> change) {
        return changed(vertex -> {
            Vector3f offset = Matrix4f.transformPoint(toWorld, vertex).subtract(center);
            return Matrix4f.transformPoint(toLocal, center.add(change.apply(offset)));
        });
    }

    private List<SceneObject> changed(UnaryOperator<Vector3f> change) {
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        for (int vertex : selection.vertices(mesh)) {
            vertices.set(vertex, change.apply(vertices.get(vertex)));
        }
        return List.of(withShape.apply(new Edited<>(shape.withVertices(vertices), selection)));
    }
}
