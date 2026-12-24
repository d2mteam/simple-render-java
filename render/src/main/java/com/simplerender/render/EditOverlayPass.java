package com.simplerender.render;

import com.simplerender.asset.polygon.Edge;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.BufferTexture;
import com.simplerender.render.gl.InstancedQuads;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.EditOverlay;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.lwjgl.opengl.GL11;

/**
 * Draws the edges, vertices and selected faces of the mesh that is being edited over the finished picture, so that
 * no effect blurs or tints them. The shaders compare them with the depth image of the scene and leave out what is
 * hidden behind a surface, except for control points, which are often inside of the shape they make.
 */
final class EditOverlayPass implements AutoCloseable {
    private static final int DEPTH_UNIT = 7;
    private static final int COLOR_UNIT = 0;
    private static final int VERTEX_UNIT = 1;
    private static final float LINE_WIDTH = 1.2f; // pixels
    private static final float POINT_SIZE = 5.0f; // pixels, less if the vertices are close together
    private static final int MEASURED_EDGES = 1000;

    private final ShaderProgram faceShader = ShaderLibrary.load("edit_face.vert", "edit_face.frag");
    private final ShaderProgram lineShader = ShaderLibrary.load("edit_line.vert", "edit_line.frag");
    private final BufferTexture vertices = new BufferTexture();       // all others only have numbers of vertices
    private final InstancedQuads faces = new InstancedQuads(3);       // the corners of a triangle
    private final InstancedQuads lines = new InstancedQuads(4);       // both ends, and 1 if they are highlighted
    private final InstancedQuads points = new InstancedQuads(4);      // the same, as lines without any length
    private PolygonMesh loadedMesh; // what the GPU has
    private MeshSelection loadedSelection;
    private PolygonMesh.Triangles loadedTriangles;
    private Set<Integer> selectedFaces;
    private float edgeLength; // of the loaded mesh on average, in its own space

    /**
     * @param overlay {@code null}: nothing to draw
     * @param scene   the scene as it was drawn, with its depth image
     * @param picture the finished picture to draw on
     */
    void render(EditOverlay overlay, CameraSnapshot camera, RenderTarget scene, RenderTarget picture) {
        if (overlay == null) {
            return;
        }
        load(overlay);
        picture.bind();
        scene.bindDepthTexture(DEPTH_UNIT);
        scene.bindColorTexture(COLOR_UNIT);
        vertices.bind(VERTEX_UNIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        prepare(faceShader, overlay, camera, scene);
        faces.drawAgain();
        prepare(lineShader, overlay, camera, scene);
        lineShader.setInt("uSceneColor", COLOR_UNIT);
        lineShader.setInt("uSeeThrough", overlay.seeThrough() ? 1 : 0);
        lineShader.setVec2("uImageSize", scene.width(), scene.height());
        lineShader.setFloat("uEdgeLength", edgeLength * Matrix4f.averageScale(overlay.modelMatrix()));
        lineShader.setInt("uIsPoint", 0);
        lineShader.setFloat("uWidth", LINE_WIDTH);
        lineShader.setInt("uIsThin", 1);
        lines.drawLines();
        lineShader.setInt("uIsThin", 0);
        lines.drawAgain();
        lineShader.setInt("uIsPoint", 1);
        lineShader.setFloat("uWidth", POINT_SIZE);
        points.drawPoints();

        GL11.glDisable(GL11.GL_BLEND);
        RenderTarget.unbindTexture(DEPTH_UNIT);
        RenderTarget.unbindTexture(COLOR_UNIT);
    }

    private static void prepare(ShaderProgram shader, EditOverlay overlay, CameraSnapshot camera, RenderTarget scene) {
        shader.use();
        shader.setMat4("uModelView", Matrix4f.multiply(camera.viewMatrix(), overlay.modelMatrix()));
        shader.setMat4("uProjection", camera.projectionMatrix(scene.aspectRatio()));
        shader.setInt("uSceneDepth", DEPTH_UNIT);
        shader.setInt("uVertices", VERTEX_UNIT);
    }

    // ---- Vertex data ------------------------------------------------------------------------

    /** Sends what has changed. While vertices are being moved, that is only where they are. */
    private void load(EditOverlay overlay) {
        PolygonMesh mesh = overlay.mesh();
        MeshSelection selection = overlay.selection();
        boolean sameParts = loadedMesh != null && mesh.faces() == loadedMesh.faces() && selection == loadedSelection;
        if (!sameParts) {
            lines.load(lines(mesh, selection));
            points.load(selection.kind() == Kind.VERTEX ? points(mesh, selection) : new float[0]);
            selectedFaces = overlay.seeThrough() ? Set.of() : selection.faces(mesh);
        }
        PolygonMesh.Triangles triangles = selectedFaces.isEmpty() ? null : mesh.triangles();
        if (!sameParts || triangles != loadedTriangles) {
            faces.load(triangles == null ? new float[0] : corners(mesh, triangles, selectedFaces));
        }
        if (mesh != loadedMesh) {
            vertices.load(places(mesh));
            edgeLength = averageLength(mesh);
        }
        loadedMesh = mesh;
        loadedSelection = selection;
        loadedTriangles = triangles;
    }

    private static float[] places(PolygonMesh mesh) {
        float[] places = new float[mesh.vertices().size() * 4];
        for (int v = 0; v < mesh.vertices().size(); v++) {
            Vector3f place = mesh.vertices().get(v);
            places[v * 4] = place.x();
            places[v * 4 + 1] = place.y();
            places[v * 4 + 2] = place.z();
        }
        return places;
    }

    /** Of some edges from all over the mesh, which is close enough. */
    private static float averageLength(PolygonMesh mesh) {
        List<Edge> edges = mesh.edges();
        int step = Math.max(1, edges.size() / MEASURED_EDGES);
        double sum = 0.0;
        int count = 0;
        for (int i = 0; i < edges.size(); i += step, count++) {
            sum += mesh.vertices().get(edges.get(i).a()).subtract(mesh.vertices().get(edges.get(i).b())).length();
        }
        return (float) (sum / Math.max(count, 1));
    }

    /**
     * All edges, highlighted ones last, so they cover the others. While vertices are being selected, the highlight
     * fades along an edge with only one selected end.
     */
    private static float[] lines(PolygonMesh mesh, MeshSelection selection) {
        boolean byVertex = selection.kind() == Kind.VERTEX;
        Set<Integer> highlighted = byVertex ? selection.elements() : selection.edges(mesh);
        HighlightedLast lines = new HighlightedLast(mesh.edges().size());
        for (int i = 0; i < mesh.edges().size(); i++) {
            Edge edge = mesh.edges().get(i);
            lines.add(edge.a(), edge.b(), highlighted.contains(byVertex ? edge.a() : i),
                    highlighted.contains(byVertex ? edge.b() : i));
        }
        return lines.data;
    }

    private static float[] points(PolygonMesh mesh, MeshSelection selection) {
        HighlightedLast points = new HighlightedLast(mesh.vertices().size());
        for (int v = 0; v < mesh.vertices().size(); v++) {
            boolean highlighted = selection.elements().contains(v);
            points.add(v, v, highlighted, highlighted);
        }
        return points.data;
    }

    /** Fills the data of lines from both sides, so that those with a highlight are drawn over the others. */
    private static final class HighlightedLast {
        final float[] data;
        private int front;
        private int back;

        HighlightedLast(int count) {
            data = new float[count * 4];
            back = data.length;
        }

        void add(int a, int b, boolean aHighlighted, boolean bHighlighted) {
            int at = front;
            if (aHighlighted || bHighlighted) {
                back -= 4;
                at = back;
            } else {
                front += 4;
            }
            data[at] = a;
            data[at + 1] = b;
            data[at + 2] = aHighlighted ? 1.0f : 0.0f;
            data[at + 3] = bHighlighted ? 1.0f : 0.0f;
        }
    }

    private static float[] corners(PolygonMesh mesh, PolygonMesh.Triangles triangles, Set<Integer> selected) {
        float[] corners = new float[triangles.corners().length];
        int count = 0;
        for (int t = 0; t < triangles.faces().length; t++) {
            if (selected.contains(triangles.faces()[t])) {
                int[] vertices = mesh.faces().get(triangles.faces()[t]).vertices();
                for (int i = t * 3; i < t * 3 + 3; i++) {
                    corners[count++] = vertices[triangles.corners()[i]];
                }
            }
        }
        return Arrays.copyOf(corners, count);
    }

    @Override
    public void close() {
        faceShader.close();
        lineShader.close();
        vertices.close();
        faces.close();
        lines.close();
        points.close();
    }
}
