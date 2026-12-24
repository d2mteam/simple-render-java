package com.simplerender.scene;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.polygon.Edge;
import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Finds the vertices, edges or faces of a mesh under the mouse or in a rectangle, but only those that can be seen:
 * what is behind a surface, of this or of another object, is left out. The control points of curves and patches are
 * an exception.
 */
public final class ElementPicker {
    /** How far from the mouse, in pixels, a vertex or an edge may be to count as hit. */
    private static final int CLICK_RADIUS = 20;

    /** A straight line in the view; a vertex counts as one without length. Nearness is 1 / distance. */
    private record Line(double x1, double y1, double nearness1, double x2, double y2, double nearness2) {
        double x(double t) {
            return x1 + (x2 - x1) * t;
        }

        double y(double t) {
            return y1 + (y2 - y1) * t;
        }

        /** Where the line is closest to a pixel: from 0 at its start to 1 at its end. */
        double closestTo(double x, double y) {
            double dx = x2 - x1;
            double dy = y2 - y1;
            double squaredLength = dx * dx + dy * dy;
            return squaredLength == 0.0 ? 0.0
                    : Math.clamp(((x - x1) * dx + (y - y1) * dy) / squaredLength, 0.0, 1.0);
        }

        boolean isVisible(DepthImage image, double t) {
            return image.isVisible(x(t), y(t), nearness1 + (nearness2 - nearness1) * t);
        }
    }

    private final ViewMapping view;
    private final List<PlacedObject> objects;
    private final PlacedObject edited;
    private final PolygonMesh mesh;
    private final boolean seeThrough;
    private final List<float[]> copies;
    private final float[] places; // x, y, w of every vertex, see ViewMapping.matrix()

    /**
     * @param objects    everything that can be seen in the scene
     * @param edited     the object the mesh belongs to
     * @param mesh       its shape
     * @param seeThrough whether nothing hides vertices and edges; faces cannot be found then
     */
    public ElementPicker(ViewMapping view, List<PlacedObject> objects, PlacedObject edited, PolygonMesh mesh,
            boolean seeThrough) {
        this(view, objects, edited, mesh, seeThrough, List.of());
    }

    /**
     * @param copies matrices from the mesh to places where it is shown again, as by a mirror: they hide what is behind
     *               them, but cannot be selected there
     */
    public ElementPicker(ViewMapping view, List<PlacedObject> objects, PlacedObject edited, PolygonMesh mesh,
            boolean seeThrough, List<float[]> copies) {
        this.copies = copies;
        this.view = view;
        this.objects = objects;
        this.edited = edited;
        this.mesh = mesh;
        this.seeThrough = seeThrough;
        float[] matrix = Matrix4f.multiply(view.matrix(), edited.modelMatrix());
        places = new float[mesh.vertices().size() * 3];
        for (int v = 0; v < mesh.vertices().size(); v++) {
            Vector3f p = mesh.vertices().get(v);
            project(matrix, p.x(), p.y(), p.z(), places, v * 3);
        }
    }

    /** The face at a pixel, or the vertex or edge closest to it. */
    public OptionalInt at(Kind kind, double x, double y) {
        int reach = kind == Kind.FACE ? 0 : CLICK_RADIUS;
        DepthImage image = draw(kind, x - reach, y - reach, x + reach, y + reach);
        if (kind == Kind.FACE) {
            int face = image.numberAt(x, y);
            return face == DepthImage.NOTHING ? OptionalInt.empty() : OptionalInt.of(face);
        }
        OptionalInt closest = OptionalInt.empty();
        double closestPixels = CLICK_RADIUS;
        for (int i = 0; i < MeshSelection.count(kind, mesh); i++) {
            Optional<Line> line = line(kind, i);
            if (line.isPresent()) {
                double t = line.get().closestTo(x, y);
                double pixels = Math.hypot(line.get().x(t) - x, line.get().y(t) - y);
                if (pixels < closestPixels && line.get().isVisible(image, t)) {
                    closest = OptionalInt.of(i);
                    closestPixels = pixels;
                }
            }
        }
        return closest;
    }

    /**
     * The vertices in a rectangle, the edges that are completely in it (or without any, those that pass through), or
     * the faces of which some part is in it.
     */
    public Set<Integer> in(Kind kind, double left, double top, double right, double bottom) {
        DepthImage image = draw(kind, left, top, right, bottom);
        if (kind == Kind.FACE) {
            return image.allNumbers();
        }
        Set<Integer> whole = new HashSet<>();
        Set<Integer> parts = new HashSet<>();
        for (int i = 0; i < MeshSelection.count(kind, mesh); i++) {
            Optional<Line> line = line(kind, i);
            if (line.isPresent()) {
                Line l = line.get();
                // The part of the line inside the rectangle, from t = start to t = end.
                double start = Math.max(Math.max(0.0, enter(l.x1(), l.x2(), left, right)),
                        enter(l.y1(), l.y2(), top, bottom));
                double end = 1.0 - Math.max(Math.max(0.0, enter(l.x2(), l.x1(), left, right)),
                        enter(l.y2(), l.y1(), top, bottom));
                if (start <= end && l.isVisible(image, (start + end) / 2)) {
                    (start == 0.0 && end == 1.0 ? whole : parts).add(i);
                }
            }
        }
        return whole.isEmpty() ? parts : whole;
    }

    /** At which part of the way between two numbers the range is entered; infinite if it never is. */
    private static double enter(double from, double to, double min, double max) {
        if (from >= min && from <= max) {
            return 0.0;
        }
        double border = from < min ? min : max;
        boolean reached = from < min ? to >= min : to <= max;
        return reached ? (border - from) / (to - from) : Double.POSITIVE_INFINITY;
    }

    /** An edge or a vertex in the view, or nothing if it is behind the camera. */
    private Optional<Line> line(Kind kind, int element) {
        int from = element;
        int to = element;
        if (kind == Kind.EDGE) {
            Edge edge = mesh.edges().get(element);
            from = edge.a();
            to = edge.b();
        }
        double near = view.camera().nearPlane();
        double[] start = { places[from * 3], places[from * 3 + 1], places[from * 3 + 2] };
        double[] end = { places[to * 3], places[to * 3 + 1], places[to * 3 + 2] };
        if (start[2] < near && end[2] < near) {
            return Optional.empty();
        }
        double[] behind = start[2] < near ? start : end;
        if (behind[2] < near) {
            double[] other = behind == start ? end : start;
            double t = (near - behind[2]) / (other[2] - behind[2]);
            for (int i = 0; i < 3; i++) {
                behind[i] += t * (other[i] - behind[i]);
            }
        }
        return Optional.of(new Line(start[0] / start[2], start[1] / start[2], 1.0 / start[2],
                end[0] / end[2], end[1] / end[2], 1.0 / end[2]));
    }

    // ---- What can be seen -------------------------------------------------------------------

    /** Draws a part of the view, with the numbers of the faces of the mesh. */
    private DepthImage draw(Kind kind, double left, double top, double right, double bottom) {
        // One more pixel on each side, because DepthImage.isVisible looks at the neighbours; none are needed for faces.
        int margin = kind == Kind.FACE ? 0 : 1;
        DepthImage image = new DepthImage(
                (int) Math.floor(Math.max(left, 0.0)) - margin, (int) Math.floor(Math.max(top, 0.0)) - margin,
                (int) Math.ceil(Math.min(right + 0.001, view.width())) + margin,
                (int) Math.ceil(Math.min(bottom + 0.001, view.height())) + margin, view.camera().nearPlane());
        if (seeThrough) {
            return image; // empty: nothing is in front of anything
        }
        for (PlacedObject object : objects) {
            if (object.id() != edited.id() && object.content() instanceof ObjectContent.Mesh other
                    && !isTransparent(other)) {
                drawOther(image, object, other);
            }
        }
        if (!isTransparent((ObjectContent.Mesh) edited.content())) {
            copies.forEach(copy -> drawCopy(image, copy));
        }
        // Everything can be seen through a transparent mesh, but clicking on it still selects its front.
        ObjectContent.Mesh content = (ObjectContent.Mesh) edited.content();
        if (kind == Kind.FACE || !isTransparent(content)) {
            PolygonMesh.Triangles triangles = mesh.triangles();
            DepthImage.Sides sides = sides(edited, content);
            for (int t = 0; t < triangles.faces().length; t++) {
                int number = triangles.faces()[t];
                Face face = mesh.faces().get(number);
                image.draw(places, face.vertices()[triangles.corners()[t * 3]],
                        face.vertices()[triangles.corners()[t * 3 + 1]],
                        face.vertices()[triangles.corners()[t * 3 + 2]], number, sides);
            }
        }
        return image;
    }

    private void drawCopy(DepthImage image, float[] copy) {
        float[] model = Matrix4f.multiply(edited.modelMatrix(), copy);
        float[] matrix = Matrix4f.multiply(view.matrix(), model);
        float[] projected = new float[mesh.vertices().size() * 3];
        for (int v = 0; v < mesh.vertices().size(); v++) {
            Vector3f p = mesh.vertices().get(v);
            project(matrix, p.x(), p.y(), p.z(), projected, v * 3);
        }
        DepthImage.Sides sides = new DepthImage.Sides(Matrix4f.isMirroring(model),
                ((ObjectContent.Mesh) edited.content()).material().doubleSided());
        PolygonMesh.Triangles triangles = mesh.triangles();
        for (int t = 0; t < triangles.faces().length; t++) {
            int[] corners = mesh.faces().get(triangles.faces()[t]).vertices();
            image.draw(projected, corners[triangles.corners()[t * 3]], corners[triangles.corners()[t * 3 + 1]],
                    corners[triangles.corners()[t * 3 + 2]], DepthImage.NOTHING, sides);
        }
    }

    private void drawOther(DepthImage image, PlacedObject object, ObjectContent.Mesh content) {
        MeshData data = content.mesh();
        FloatBuffer positions = data.positionBuffer();
        float[] matrix = Matrix4f.multiply(view.matrix(), object.modelMatrix());
        float[] projected = new float[positions.limit()];
        for (int i = 0; i + 2 < projected.length; i += 3) {
            project(matrix, positions.get(i), positions.get(i + 1), positions.get(i + 2), projected, i);
        }
        IntBuffer indices = data.indexBuffer();
        DepthImage.Sides sides = sides(object, content);
        for (int i = 0; i + 2 < indices.limit(); i += 3) {
            image.draw(projected, indices.get(i), indices.get(i + 1), indices.get(i + 2), DepthImage.NOTHING, sides);
        }
    }

    private static boolean isTransparent(ObjectContent.Mesh content) {
        return content.material().alphaMode() == MaterialData.AlphaMode.BLEND;
    }

    /** The renderer leaves out the back of triangles, unless the material shows both sides. */
    private static DepthImage.Sides sides(PlacedObject object, ObjectContent.Mesh content) {
        return new DepthImage.Sides(Matrix4f.isMirroring(object.modelMatrix()), content.material().doubleSided());
    }

    /** Writes x, y and w of a point into {@code out}. */
    private static void project(float[] m, float x, float y, float z, float[] out, int at) {
        out[at] = m[0] * x + m[4] * y + m[8] * z + m[12];
        out[at + 1] = m[1] * x + m[5] * y + m[9] * z + m[13];
        out[at + 2] = m[3] * x + m[7] * y + m[11] * z + m[15];
    }
}
