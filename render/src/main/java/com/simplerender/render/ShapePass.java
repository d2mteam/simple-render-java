package com.simplerender.render;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.GpuMesh;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import org.lwjgl.opengl.GL11;

/**
 * Draws the meshes without their materials, for the view modes {@code SOLID} and {@code WIREFRAME}. Both sides of a
 * surface are shown. Wires leave the depth image empty, so nothing hides what is drawn afterwards either.
 */
final class ShapePass implements AutoCloseable {
    private final GpuResourceCache resources;
    private final ShaderProgram solidShader = ShaderLibrary.load("mesh.vert", "solid.frag");
    private final ShaderProgram wireShader = ShaderLibrary.load("mesh.vert", "wire.frag");
    private final FrustumCuller culler = new FrustumCuller();

    ShapePass(GpuResourceCache resources) {
        this.resources = resources;
    }

    /** Clears the target to {@code background} and draws the grey surfaces, or only the edges. */
    void render(SceneSnapshot scene, boolean wires, Vector3f background, RenderTarget target) {
        CameraSnapshot camera = scene.camera();
        float[] viewProjection = Matrix4f.multiply(camera.projectionMatrix(target.aspectRatio()), camera.viewMatrix());
        target.bind();
        GL11.glDepthMask(true); // must be on for glClear to clear depth
        GL11.glClearColor(background.x(), background.y(), background.z(), 1.0f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glClearColor(0.0f, 0.0f, 0.0f, 0.0f);

        ShaderProgram shader = wires ? wireShader : solidShader;
        shader.use();
        shader.setMat4("uViewProjection", viewProjection);
        shader.setMat4("uView", camera.viewMatrix());
        shader.setVec4("uColor", 0.62f, 0.66f, 0.72f, 0.75f);
        if (wires) {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
        } else {
            GL11.glEnable(GL11.GL_DEPTH_TEST);
        }
        culler.update(viewProjection);
        for (MeshItem item : scene.meshes()) {
            if (culler.isVisible(item.mesh(), item.modelMatrix())) {
                shader.setMat4("uModel", item.modelMatrix());
                GpuMesh mesh = resources.mesh(item.mesh());
                if (wires) {
                    mesh.drawLines();
                } else {
                    mesh.draw();
                }
            }
        }
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    @Override
    public void close() {
        solidShader.close();
        wireShader.close();
    }
}
