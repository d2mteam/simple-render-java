package com.simplerender.render;

import com.simplerender.math.Matrix4f;
import com.simplerender.render.gl.FullscreenQuad;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.PostProcessSettings;

/**
 * Turns the finished scene (HDR colour + depth) into the final image. The steps are:
 * <pre>
 *   depth of field ─► motion blur ─► bloom ─► tone mapping (and all colour changes) ─► finish
 * </pre>
 * The first three are skipped when they are switched off. "Finish" is anti-aliasing, film grain and
 * the rounding to 8 bits.
 */
final class PostProcessPass implements AutoCloseable {
    private static final int IMAGE_UNIT = 7;
    private static final int DEPTH_UNIT = 8;
    private static final int SECOND_IMAGE_UNIT = 9;

    private final RenderTargetPool pool;
    private final BloomPass bloomPass;
    private final ShaderProgram dofPrepareShader = ShaderLibrary.loadScreenShader("dof_prepare.frag");
    private final ShaderProgram dofShader = ShaderLibrary.loadScreenShader("dof.frag");
    private final ShaderProgram motionBlurShader = ShaderLibrary.loadScreenShader("motion_blur.frag");
    private final ShaderProgram toneMapShader = ShaderLibrary.loadScreenShader("tone_map.frag");
    private final ShaderProgram finishShader = ShaderLibrary.loadScreenShader("finish.frag");
    private final FullscreenQuad quad = new FullscreenQuad();
    private float[] previousViewProjection; // null when there is no previous frame to compare with
    private int frame;

    PostProcessPass(RenderTargetPool pool) {
        this.pool = pool;
        bloomPass = new BloomPass(pool);
    }

    void render(RenderTarget scene, RenderTarget output, CameraSnapshot camera, PostProcessSettings settings) {
        scene.bindDepthTexture(DEPTH_UNIT);
        RenderTarget image = scene;
        if (settings.depthOfField) {
            image = depthOfField(image, camera, settings);
        }
        if (settings.motionBlur) {
            image = motionBlur(image, camera, settings);
        } else {
            previousViewProjection = null;
        }
        RenderTarget bloom = settings.bloom ? bloomPass.render(image, settings) : null;
        RenderTarget toneMapped = toneMap(image, bloom, settings);
        finish(toneMapped, output, settings);

        RenderTarget.unbindTexture(IMAGE_UNIT);
        RenderTarget.unbindTexture(DEPTH_UNIT);
        RenderTarget.unbindTexture(SECOND_IMAGE_UNIT);
    }

    /** Makes the next frame independent of the last one, for example because the image size has changed. */
    void forgetPreviousFrame() {
        previousViewProjection = null;
    }

    private RenderTarget depthOfField(RenderTarget image, CameraSnapshot camera, PostProcessSettings settings) {
        RenderTarget halfSize = pool.borrow(RenderTarget.Format.HDR, (image.width() + 1) / 2, (image.height() + 1) / 2);
        RenderTarget result = pool.borrow(RenderTarget.Format.HDR, image.width(), image.height());
        for (ShaderProgram shader : new ShaderProgram[] { dofPrepareShader, dofShader }) {
            shader.use();
            shader.setInt("uSceneDepth", DEPTH_UNIT);
            shader.setMat4("uProjection", camera.projectionMatrix(image.aspectRatio()));
            shader.setFloat("uFocus", settings.dofFocus);
            shader.setFloat("uBlur", Math.max(settings.dofScale, 0.01f) / 100.0f);
        }
        draw(dofPrepareShader, image, halfSize);
        halfSize.bindColorTexture(SECOND_IMAGE_UNIT);
        dofShader.use();
        dofShader.setInt("uHalfSize", SECOND_IMAGE_UNIT);
        draw(dofShader, image, result);
        return result;
    }

    private RenderTarget motionBlur(RenderTarget image, CameraSnapshot camera, PostProcessSettings settings) {
        float[] viewProjection = Matrix4f.multiply(camera.projectionMatrix(image.aspectRatio()), camera.viewMatrix());
        float[] previous = previousViewProjection;
        previousViewProjection = viewProjection;
        if (previous == null || java.util.Arrays.equals(previous, viewProjection)) {
            return image;
        }
        RenderTarget result = pool.borrow(RenderTarget.Format.HDR, image.width(), image.height());
        motionBlurShader.use();
        motionBlurShader.setInt("uSceneDepth", DEPTH_UNIT);
        motionBlurShader.setMat4("uToPreviousFrame", Matrix4f.multiply(previous, Matrix4f.invert(viewProjection)));
        motionBlurShader.setFloat("uStrength", settings.motionBlurStrength);
        draw(motionBlurShader, image, result);
        return result;
    }

    private RenderTarget toneMap(RenderTarget image, RenderTarget bloom, PostProcessSettings settings) {
        RenderTarget result = pool.borrow(RenderTarget.Format.RGB10, image.width(), image.height());
        toneMapShader.use();
        toneMapShader.setInt("uBloom", SECOND_IMAGE_UNIT);
        toneMapShader.setFloat("uBloomStrength", bloom == null ? 0.0f : settings.bloomStrength);
        toneMapShader.setFloat("uExposure", settings.exposure);
        toneMapShader.setFloat("uSaturation", settings.colorGrading ? settings.saturation : 1.0f);
        toneMapShader.setFloat("uVignette", settings.vignette ? settings.vignetteIntensity : 0.0f);
        toneMapShader.setInt("uToneMapper", settings.toneMapping ? settings.toneMapper.ordinal() : -1);
        if (bloom != null) {
            bloom.bindColorTexture(SECOND_IMAGE_UNIT);
        }
        draw(toneMapShader, image, result);
        return result;
    }

    private void finish(RenderTarget image, RenderTarget output, PostProcessSettings settings) {
        finishShader.use();
        finishShader.setInt("uAntiAliasing", settings.antiAliasing ? 1 : 0);
        finishShader.setFloat("uGrain", settings.filmGrain ? settings.filmGrainIntensity : 0.0f);
        finishShader.setInt("uFrame", frame++);
        draw(finishShader, image, output);
    }

    /** Runs {@code shader} for every pixel of {@code target}; it reads {@code image} as {@code uImage}. */
    private void draw(ShaderProgram shader, RenderTarget image, RenderTarget target) {
        shader.use();
        shader.setInt("uImage", IMAGE_UNIT);
        image.bindColorTexture(IMAGE_UNIT);
        target.bind();
        quad.draw();
    }

    @Override
    public void close() {
        bloomPass.close();
        dofPrepareShader.close();
        dofShader.close();
        motionBlurShader.close();
        toneMapShader.close();
        finishShader.close();
        quad.close();
    }
}
