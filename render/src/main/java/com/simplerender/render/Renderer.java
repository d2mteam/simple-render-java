package com.simplerender.render;

import com.simplerender.asset.HdrImage;
import com.simplerender.render.gl.GlContext;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.SceneSnapshot;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns a {@link SceneSnapshot} into pixels.
 *
 * <p>Each frame runs these passes and then reads the result back:
 * <pre>
 *   ScenePass             environment + meshes ──► sceneTarget (HDR colour + depth)
 *   AmbientOcclusionPass  darker corners       ──► sceneTarget
 *   ScenePass             what one sees through ─► sceneTarget
 *   ParticlePass          particles            ──► sceneTarget
 *   PostProcessPass       sceneTarget          ──► finalTarget (8 bit colour)
 *   EditOverlayPass       edges of a mesh      ──► finalTarget, while it is being edited
 *   read back             finalTarget          ──► FrameListener (BGRA bytes)
 * </pre>
 *
 * <p><b>Threading:</b> the constructor creates an OpenGL context that is bound to the
 * calling thread. Every method must be called from that same thread; the class does no
 * locking of its own. {@code com.simplerender.engine.Engine} owns that thread.
 */
public final class Renderer implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(Renderer.class);

    private final GlContext context;
    private final GpuResourceCache resources;
    private final RenderTargetPool pool = new RenderTargetPool();
    private final ScenePass scenePass;
    private final AmbientOcclusionPass ambientOcclusionPass;
    private final ParticlePass particlePass;
    private final PostProcessPass postProcessPass;
    private final EditOverlayPass editOverlayPass;
    private RenderTarget sceneTarget;
    private RenderTarget finalTarget;
    private PostProcessSettings postProcessSettings = new PostProcessSettings();
    private ByteBuffer readbackBuffer;

    public Renderer(String sceneShader) {
        context = GlContext.createOffscreen();
        try {
            resources = new GpuResourceCache();
            scenePass = new ScenePass(resources, sceneShader, pool);
            ambientOcclusionPass = new AmbientOcclusionPass(pool);
            particlePass = new ParticlePass();
            postProcessPass = new PostProcessPass(pool);
            editOverlayPass = new EditOverlayPass();
            createTargets(1, 1);
        } catch (RuntimeException e) {
            context.close(); // e.g. a shader failed to compile
            throw e;
        }
    }

    /** Draws one frame and hands the finished image to {@code output}. */
    public void render(SceneSnapshot scene, FrameListener output) {
        scenePass.render(scene, sceneTarget);
        if (postProcessSettings.ssao) {
            ambientOcclusionPass.render(sceneTarget, scene.camera(), postProcessSettings);
        }
        scenePass.renderSeeThrough(scene, sceneTarget); // after the occlusion, which must not darken glass
        particlePass.render(scene, sceneTarget);
        postProcessPass.render(sceneTarget, finalTarget, scene.camera(), postProcessSettings);
        editOverlayPass.render(scene.editOverlay(), scene.camera(), sceneTarget, finalTarget);
        readBack(output);
        pool.endFrame();
        scenePass.endFrame();
        resources.endFrame();
    }

    /**
     * Like {@link #render}, but with the colours of a path traced picture of the same scene and size: the scene is
     * drawn for its depth, then come the particles and the effects. Ambient occlusion and anti-aliasing are left
     * out, as the traced picture has both.
     */
    public void renderTraced(SceneSnapshot scene, HdrImage traced, FrameListener output) {
        PostProcessSettings settings = postProcessSettings.copy();
        settings.ssao = false;
        settings.antiAliasing = false;
        scenePass.render(scene, sceneTarget);
        scenePass.renderSeeThrough(scene, sceneTarget); // for the depth of glass
        TracedPicturePass.render(traced, sceneTarget);
        particlePass.render(scene, sceneTarget);
        postProcessPass.forgetPreviousFrame(); // no motion blur: the picture stands for one moment
        postProcessPass.render(sceneTarget, finalTarget, scene.camera(), settings);
        postProcessPass.forgetPreviousFrame();
        readBack(output);
        pool.endFrame();
        scenePass.endFrame();
        resources.endFrame();
    }

    /** Changes the output size in pixels. Cheap to call with an unchanged size. */
    public void resize(int width, int height) {
        if (width <= 0 || height <= 0 || (width == finalTarget.width() && height == finalTarget.height())) {
            return;
        }
        sceneTarget.close();
        finalTarget.close();
        createTargets(width, height);
        postProcessPass.forgetPreviousFrame();
        logger.debug("Render size is now {}x{}", width, height);
    }

    /** Switches the scene shader (one of {@link ShaderLibrary#SCENE_SHADERS}). */
    public void setSceneShader(String name) {
        scenePass.setShader(name);
    }

    /** The renderer keeps a reference; pass a copy if you intend to keep editing it. */
    public void setPostProcessSettings(PostProcessSettings settings) {
        this.postProcessSettings = settings;
    }

    @Override
    public void close() {
        scenePass.close();
        ambientOcclusionPass.close();
        particlePass.close();
        postProcessPass.close();
        editOverlayPass.close();
        pool.close();
        sceneTarget.close();
        finalTarget.close();
        resources.close();
        context.close();
    }

    private void createTargets(int width, int height) {
        sceneTarget = RenderTarget.hdrWithDepth(width, height);
        finalTarget = RenderTarget.colorOnly(width, height);
    }

    private void readBack(FrameListener output) {
        int size = finalTarget.width() * finalTarget.height() * 4;
        // The one for a large picture is not kept for the view.
        if (readbackBuffer == null || readbackBuffer.capacity() < size || readbackBuffer.capacity() / 4 > size) {
            readbackBuffer = BufferUtils.createByteBuffer(size);
        }
        readbackBuffer.clear().limit(size);
        finalTarget.readPixelsBgra(readbackBuffer);
        output.onFrame(readbackBuffer, finalTarget.width(), finalTarget.height());
    }
}
