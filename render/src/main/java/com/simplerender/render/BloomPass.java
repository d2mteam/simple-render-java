package com.simplerender.render;

import com.simplerender.render.gl.FullscreenQuad;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.PostProcessSettings;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.GL11;

/**
 * Computes the glow around bright things. The bright parts of the image are halved in size again
 * and again; on the way back up the small, blurry versions are mixed into the larger ones.
 */
final class BloomPass implements AutoCloseable {
    private static final int IMAGE_UNIT = 7;
    /** The smallest version is at least this many pixels wide and high. */
    private static final int SMALLEST = 8;
    /** Versions with more rows than this are left out, so a large image has the same glow as a small one. */
    private static final int MOST_ROWS = 540;

    private final RenderTargetPool pool;
    private final ShaderProgram downShader = ShaderLibrary.loadScreenShader("bloom_down.frag");
    private final ShaderProgram upShader = ShaderLibrary.loadScreenShader("bloom_up.frag");
    private final FullscreenQuad quad = new FullscreenQuad();

    BloomPass(RenderTargetPool pool) {
        this.pool = pool;
    }

    /** Returns the light to add to {@code image} (after its exposure), in half its size. */
    RenderTarget render(RenderTarget image, PostProcessSettings settings) {
        List<RenderTarget> versions = new ArrayList<>();
        downShader.use();
        downShader.setInt("uImage", IMAGE_UNIT);
        downShader.setFloat("uExposure", settings.exposure);
        downShader.setFloat("uThreshold", settings.bloomThreshold);
        RenderTarget larger = image;
        do {
            RenderTarget half = pool.borrow(RenderTarget.Format.HDR, larger.width() / 2, larger.height() / 2);
            downShader.setInt("uFirst", versions.isEmpty() ? 1 : 0);
            larger.bindColorTexture(IMAGE_UNIT);
            half.bind();
            quad.draw();
            versions.add(half);
            larger = half;
        } while (Math.min(larger.width(), larger.height()) >= 2 * SMALLEST);

        upShader.use();
        upShader.setInt("uImage", IMAGE_UNIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        for (int i = versions.size() - 2; i >= 0; i--) {
            RenderTarget target = versions.get(i);
            upShader.setFloat("uSpread", target.height() > MOST_ROWS ? 1.0f : spread(settings.bloomRadius));
            versions.get(i + 1).bindColorTexture(IMAGE_UNIT);
            target.bind();
            quad.draw();
        }
        GL11.glDisable(GL11.GL_BLEND);
        RenderTarget.unbindTexture(IMAGE_UNIT);
        return versions.get(0);
    }

    /** How much of each version comes from the smaller ones. Never nothing, never everything. */
    private static float spread(float bloomRadius) {
        return 0.05f + 0.9f * Math.clamp(bloomRadius, 0.0f, 1.0f);
    }

    @Override
    public void close() {
        downShader.close();
        upShader.close();
        quad.close();
    }
}
