package com.simplerender.render;

import com.simplerender.render.gl.FullscreenQuad;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.PostProcessSettings;
import org.lwjgl.opengl.GL11;

/**
 * Darkens corners and gaps, where little light from the surroundings arrives. It works on the
 * opaque part of the scene with nothing but the depth image; the background stays as it is.
 */
final class AmbientOcclusionPass implements AutoCloseable {
    private static final int DEPTH_UNIT = 7;
    private static final int OCCLUSION_UNIT = 8;
    /** The occlusion is computed for every second pixel in each direction, which is four times faster. */
    private static final int STEP = 2;

    private final RenderTargetPool pool;
    private final ShaderProgram occlusionShader = ShaderLibrary.loadScreenShader("ssao.frag");
    private final ShaderProgram applyShader = ShaderLibrary.loadScreenShader("ssao_apply.frag");
    private final FullscreenQuad quad = new FullscreenQuad();

    AmbientOcclusionPass(RenderTargetPool pool) {
        this.pool = pool;
    }

    void render(RenderTarget scene, CameraSnapshot camera, PostProcessSettings settings) {
        RenderTarget occlusion = pool.borrow(RenderTarget.Format.RG16F,
                (scene.width() + STEP - 1) / STEP, (scene.height() + STEP - 1) / STEP);
        float[] projection = camera.projectionMatrix(scene.aspectRatio());
        scene.bindDepthTexture(DEPTH_UNIT);

        occlusion.bind();
        occlusionShader.use();
        occlusionShader.setInt("uSceneDepth", DEPTH_UNIT);
        occlusionShader.setMat4("uProjection", projection);
        occlusionShader.setInt("uStep", STEP);
        occlusionShader.setFloat("uRadius", Math.max(settings.ssaoRadius, 0.001f));
        quad.draw();

        scene.bindWithoutDepth();
        applyShader.use();
        applyShader.setInt("uSceneDepth", DEPTH_UNIT);
        applyShader.setMat4("uProjection", projection);
        applyShader.setInt("uOcclusion", OCCLUSION_UNIT);
        applyShader.setInt("uStep", STEP);
        applyShader.setFloat("uStrength", settings.ssaoStrength);
        occlusion.bindColorTexture(OCCLUSION_UNIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ZERO, GL11.GL_SRC_COLOR); // multiply
        quad.draw();
        GL11.glDisable(GL11.GL_BLEND);

        RenderTarget.unbindTexture(DEPTH_UNIT);
        RenderTarget.unbindTexture(OCCLUSION_UNIT);
    }

    @Override
    public void close() {
        occlusionShader.close();
        applyShader.close();
        quad.close();
    }
}
