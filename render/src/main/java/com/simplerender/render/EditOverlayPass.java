package com.simplerender.render;

import com.simplerender.asset.polygon.Edge;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.InstancedQuads;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.EditOverlay;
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
    private static final float LINE_WIDTH = 1.2f; // pixels
    private static final float POINT_SIZE = 5.0f; // pixels, less if the vertices are close together

    private final ShaderProgram faceShader = ShaderLibrary.load("edit_face.vert", "edit_face.frag");
    private final ShaderProgram lineShader = ShaderLibrary.load("edit_line.vert", "edit_line.frag");
    private final InstancedQuads faces = new InstancedQuads(3, 3, 3); // the corners of a triangle
    private final InstancedQuads lines = new InstancedQuads(4, 4);    // both ends: place, 1 if highlighted
    private final InstancedQuads points = new InstancedQuads(4);      // the same for a single place
    private PolygonMesh loadedMesh; // what the quads were made from
    private MeshSelection loadedSelection;
    private float edgeLength; // of the loaded mesh on average, in its own space

    /**
     * @param overlay {@code null}: nothing to draw
     * @param scene   the scene as it was drawn, for its depth image
     * @param picture the finished picture to draw on
     */
    void render(EditOverlay overlay, CameraSnapshot camera, RenderTarget scene, RenderTarget picture) {
        if (overlay == null) {
            return;
        }
        if (overlay.mesh() != loadedMesh || overlay.selection() != loadedSelection) {
            loadedMesh = overlay.mesh();
            loadedSelection = overlay.selection();
            faces.load(selectedTriangles(loadedMesh,
                    overlay.seeThrough() ? Set.of() : loadedSelection.faces(loadedMesh)));
            lines.load(lines(loadedMesh, loadedSelection));
            points.load(loadedSelection.kind() == Kind.VERTEX ? points(loadedMesh, loadedSelection) : new float[0]);
            edgeLength = averageLength(loadedMesh);
        }
        picture.bind();
        scene.bindDepthTexture(DEPTH_UNIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        prepare(faceShader, overlay, camera, scene);
        faces.drawAgain();
        prepare(lineShader, overlay, camera, scene);
        lineShader.setInt("uSeeThrough", overlay.seeThrough() ? 1 : 0);
        lineShader.setVec2("uImageSize", scene.width(), scene.height());
        lineShader.setFloat("uEdgeLength", edgeLength * Matrix4f.averageScale(overlay.modelMatrix()));
        lineShader.setInt("uIsPoint", 0);
        lineShader.setFloat("uWidth", LINE_WIDTH);
        lines.drawAgain();
        lineShader.setInt("uIsPoint", 1);
        lineShader.setFloat("uWidth", POINT_SIZE);
        points.drawAgain();

        GL11.glDisable(GL11.GL_BLEND);
        RenderTarget.unbindTexture(DEPTH_UNIT);
    }

    private static void prepare(ShaderProgram shader, EditOverlay overlay, CameraSnapshot camera, RenderTarget scene) {
        shader.use();
        shader.setMat4("uModelView", Matrix4f.multiply(camera.viewMatrix(), overlay.modelMatrix()));
        shader.setMat4("uProjection", camera.projectionMatrix(scene.aspectRatio()));
        shader.setInt("uSceneDepth", DEPTH_UNIT);
    }

    // ---- Vertex data ------------------------------------------------------------------------

    private static float averageLength(PolygonMesh mesh) {
        double sum = 0.0;
        for (Edge edge : mesh.edges()) {
            sum += mesh.vertices().get(edge.a()).subtract(mesh.vertices().get(edge.b())).length();
        }
        return (float) (sum / Math.max(mesh.edges().size(), 1));
    }

    /** While vertices are being selected, the highlight fades along an edge with only one selected end. */
    private static float[] lines(PolygonMesh mesh, MeshSelection selection) {
        boolean byVertex = selection.kind() == Kind.VERTEX;
        Set<Integer> highlighted = byVertex ? selection.elements() : selection.edges(mesh);
        List<Edge> edges = mesh.edges();
        float[] lines = new float[edges.size() * 8];
        int at = 0;
        for (int pass = 0; pass < 2; pass++) { // highlighted lines come last, so they cover the others
            for (int i = 0; i < edges.size(); i++) {
                Edge edge = edges.get(i);
                boolean a = highlighted.contains(byVertex ? edge.a() : i);
                boolean b = highlighted.contains(byVertex ? edge.b() : i);
                if ((a || b) == (pass == 1)) {
                    at = put(lines, at, mesh.vertices().get(edge.a()), a);
                    at = put(lines, at, mesh.vertices().get(edge.b()), b);
                }
            }
        }
        return lines;
    }

    private static float[] points(PolygonMesh mesh, MeshSelection selection) {
        List<Vector3f> vertices = mesh.vertices();
        float[] points = new float[vertices.size() * 4];
        int at = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int v = 0; v < vertices.size(); v++) {
                if (selection.elements().contains(v) == (pass == 1)) {
                    at = put(points, at, vertices.get(v), pass == 1);
                }
            }
        }
        return points;
    }

    private static float[] selectedTriangles(PolygonMesh mesh, Set<Integer> selected) {
        if (selected.isEmpty()) {
            return new float[0];
        }
        PolygonMesh.Triangles triangles = mesh.triangles();
        float[] corners = new float[selected.stream().mapToInt(f -> mesh.faces().get(f).size() - 2).sum() * 9];
        int at = 0;
        for (int i = 0; i < triangles.corners().length; i++) {
            int face = triangles.faces()[i / 3];
            if (selected.contains(face)) {
                at = put(corners, at, mesh.corner(mesh.faces().get(face), triangles.corners()[i]));
            }
        }
        return corners;
    }

    private static int put(float[] data, int at, Vector3f place, boolean highlighted) {
        int next = put(data, at, place);
        data[next] = highlighted ? 1.0f : 0.0f;
        return next + 1;
    }

    private static int put(float[] data, int at, Vector3f place) {
        data[at] = place.x();
        data[at + 1] = place.y();
        data[at + 2] = place.z();
        return at + 3;
    }

    @Override
    public void close() {
        faceShader.close();
        lineShader.close();
        faces.close();
        lines.close();
        points.close();
    }
}
