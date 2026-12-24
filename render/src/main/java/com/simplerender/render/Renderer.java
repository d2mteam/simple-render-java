package com.simplerender.render;

import com.simplerender.asset.HdrImage;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.GlContext;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.scene.Environment;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.ViewMode;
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
 * In the view modes that show no materials, {@link ShapePass} takes the place of {@code ScenePass}.
 *
 * <p><b>Threading:</b> the constructor creates an OpenGL context that is bound to the
 * calling thread. Every method must be called from that same thread; the class does no
 * locking of its own. {@code com.simplerender.engine.Engine} owns that thread.
 */
public final class Renderer implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(Renderer.class);
    /** Behind the objects in all view modes but {@link ViewMode#RENDERED}. */
    private static final Environment BACKDROP = grey(0.045f);
    /** The same for {@link ViewMode#MATERIAL}, where the tone mapping makes it darker. */
    private static final Environment MATERIAL_BACKDROP = grey(0.1f);

    private final GlContext context;
    private final GpuResourceCache resources;
    private final RenderTargetPool pool = new RenderTargetPool();
    private final ScenePass scenePass;
    private final ShapePass shapePass;
    private final AmbientOcclusionPass ambientOcclusionPass;
    private final ParticlePass particlePass;
    private final PostProcessPass postProcessPass;
    private final EditOverlayPass editOverlayPass;
    private RenderTarget sceneTarget;
    private RenderTarget finalTarget;
    private ViewMode viewMode = ViewMode.RENDERED;
    private PostProcessSettings postProcessSettings = new PostProcessSettings();
    private ByteBuffer readbackBuffer;

    public Renderer() {
        context = GlContext.createOffscreen();
        try {
            resources = new GpuResourceCache();
            scenePass = new ScenePass(resources, pool);
            shapePass = new ShapePass(resources);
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
        boolean finished = viewMode == ViewMode.RENDERED;
        SceneSnapshot shown = finished ? scene : StudioLight.on(scene);
        PostProcessSettings effects = finished ? postProcessSettings : previewEffects();
        if (viewMode.showsMaterials()) {
            Environment background = finished ? scene.environment()
                    : viewMode == ViewMode.MATERIAL ? MATERIAL_BACKDROP : BACKDROP;
            scenePass.render(shown, background, viewMode == ViewMode.NORMALS, sceneTarget);
        } else {
            shapePass.render(shown, viewMode == ViewMode.WIREFRAME, BACKDROP.color(), sceneTarget);
        }
        if (effects.ssao) {
            ambientOcclusionPass.render(sceneTarget, scene.camera(), effects);
        }
        if (viewMode.showsMaterials()) {
            scenePass.renderSeeThrough(shown, sceneTarget); // after the occlusion, which must not darken glass
        }
        particlePass.render(shown, sceneTarget);
        postProcessPass.render(sceneTarget, finalTarget, scene.camera(), effects);
        editOverlayPass.render(scene.editOverlay(), scene.camera(), sceneTarget, finalTarget);
        readBack(output);
        endFrame(viewMode.showsMaterials());
    }

    private static Environment grey(float brightness) {
        return Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = new Vector3f(brightness, brightness, brightness);
        });
    }

    /** Nothing that hides or tints what the view mode is there to show. */
    private PostProcessSettings previewEffects() {
        PostProcessSettings effects = new PostProcessSettings();
        effects.bloom = false;
        effects.vignette = false;
        effects.ssao = viewMode == ViewMode.SOLID || viewMode == ViewMode.MATERIAL;
        effects.antiAliasing = viewMode != ViewMode.WIREFRAME; // lines are smooth already
        effects.toneMapping = viewMode == ViewMode.MATERIAL && postProcessSettings.toneMapping;
        effects.toneMapper = postProcessSettings.toneMapper;
        return effects;
    }

    /**
     * Like {@link #render}, but with the colours of a path traced picture of the same scene and size: the scene is
     * drawn for its depth, then come the particles and the effects. Ambient occlusion and anti-aliasing are left
     * out, as the traced picture has both. The view mode does not matter.
     */
    public void renderTraced(SceneSnapshot scene, HdrImage traced, FrameListener output) {
        PostProcessSettings settings = postProcessSettings.copy();
        settings.ssao = false;
        settings.antiAliasing = false;
        scenePass.render(scene, scene.environment(), false, sceneTarget);
        scenePass.renderSeeThrough(scene, sceneTarget); // for the depth of glass
        TracedPicturePass.render(traced, sceneTarget);
        particlePass.render(scene, sceneTarget);
        postProcessPass.forgetPreviousFrame(); // no motion blur: the picture stands for one moment
        postProcessPass.render(sceneTarget, finalTarget, scene.camera(), settings);
        postProcessPass.forgetPreviousFrame();
        readBack(output);
        endFrame(true);
    }

    /** @param withMaterials whether the frame showed any; if not, their shaders and textures are kept for later */
    private void endFrame(boolean withMaterials) {
        pool.endFrame();
        if (withMaterials) {
            scenePass.endFrame();
        }
        resources.endFrame(withMaterials);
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

    public void setViewMode(ViewMode viewMode) {
        this.viewMode = viewMode;
    }

    /** The renderer keeps a reference; pass a copy if you intend to keep editing it. */
    public void setPostProcessSettings(PostProcessSettings settings) {
        this.postProcessSettings = settings;
    }

    @Override
    public void close() {
        scenePass.close();
        shapePass.close();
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
