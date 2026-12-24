package com.simplerender.render;

import com.simplerender.asset.MaterialData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the environment and every visible mesh with lighting into an HDR colour + depth target, in two
 * steps: {@link #render} the background and what is opaque, then {@link #renderSeeThrough} what can be looked
 * through. Shadow maps and the maps for the environment's light are made first; the shaders for the lighting
 * itself are {@code lighting.glsl}, {@code shadow.glsl}, {@code environment.glsl} and, for light that passes
 * through a surface, {@code transmission.glsl}.
 */
final class ScenePass implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(ScenePass.class);

    private static final int NO_CULLING = 0;
    /** So many of the nearest transmissive objects see each other; those farther away share one copy. */
    private static final int MAX_PICTURE_COPIES = 8;

    private final GpuResourceCache resources;
    private final MaterialBinder materials;
    private final NodeMaterials nodeMaterials;
    private final FrustumCuller culler = new FrustumCuller();
    private final ShadowMaps shadows;
    private final EnvironmentPass environment = new EnvironmentPass();
    private final Refraction refraction;
    private final List<MeshItem> seeThrough = new ArrayList<>(); // of the frame, for renderSeeThrough
    private ShaderProgram glassShader; // for transmissive materials, compiled when there is one
    private ShaderProgram shader;
    private ShaderProgram simpleShader; // the same for materials that MaterialBinder.isSimple, but faster
    private String shaderName;

    ScenePass(GpuResourceCache resources, String shaderName, RenderTargetPool pool) {
        this.resources = resources;
        this.refraction = new Refraction(resources, pool);
        this.materials = new MaterialBinder(resources);
        this.nodeMaterials = new NodeMaterials(resources);
        this.shadows = new ShadowMaps(resources, materials, nodeMaterials);
        setShader(shaderName);
    }

    /**
     * Switches to another scene shader; does nothing if it is already active. If the new
     * shader does not compile, the current one stays in use (the very first one must compile).
     */
    void setShader(String name) {
        String resolved = ShaderLibrary.resolveSceneShader(name);
        if (resolved.equals(shaderName)) {
            return;
        }
        ShaderProgram next;
        ShaderProgram nextSimple;
        try {
            next = ShaderLibrary.loadSceneShader(resolved);
            nextSimple = ShaderLibrary.loadSimpleSceneShader(resolved);
        } catch (RuntimeException e) {
            if (shader == null) {
                throw e;
            }
            logger.error("Could not switch to shader '{}', keeping '{}'", resolved, shaderName, e);
            return;
        }
        if (shader != null) {
            shader.close();
            simpleShader.close();
        }
        closeGlassShader();
        shader = next;
        simpleShader = nextSimple;
        shaderName = resolved;
        for (ShaderProgram program : List.of(shader, simpleShader)) {
            assignTextureUnits(program);
        }
        nodeMaterials.setSceneShader(resolved + ".frag", program -> {
            ShadowMaps.assignTextureUnits(program);
            EnvironmentPass.assignTextureUnits(program);
            Refraction.assignTextureUnits(program);
        });
    }

    /** Clears the target and draws the background and the opaque objects. */
    void render(SceneSnapshot scene, RenderTarget target) {
        CameraSnapshot camera = scene.camera();
        float[] viewProjection = viewProjection(camera, target);

        // These two draw into maps of their own first; then the scene is drawn.
        shadows.render(scene, target.aspectRatio());
        environment.update(scene.environment());

        target.bind();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true); // must be on for glClear to clear depth
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        environment.drawBackground(scene.environment(), camera, target.aspectRatio());

        // Opaque (and alpha-masked) objects now, in scene order; what one can look through is kept for later.
        culler.update(viewProjection);
        seeThrough.clear();
        List<MeshItem> opaque = new ArrayList<>();
        for (MeshItem item : scene.meshes()) {
            if (culler.isVisible(item.mesh(), item.modelMatrix())) {
                boolean blended = item.material().alphaMode() == MaterialData.AlphaMode.BLEND;
                (blended || refracts(item.material()) ? seeThrough : opaque).add(item);
            }
        }
        beginMeshes(scene, viewProjection);
        opaque.forEach(item -> draw(item, item.material().doubleSided() ? NO_CULLING : GL11.GL_BACK));
        endMeshes();
    }

    /**
     * Draws the transparent and transmissive objects that {@link #render} left out, from far to near, so that
     * each one shows what is already behind it.
     */
    void renderSeeThrough(SceneSnapshot scene, RenderTarget target) {
        if (seeThrough.isEmpty()) {
            return;
        }
        CameraSnapshot camera = scene.camera();
        float[] viewProjection = viewProjection(camera, target);
        Vector3f eye = camera.position();
        seeThrough.sort(Comparator.comparingDouble((MeshItem item) -> distance(eye, item)).reversed());
        int glasses = (int) seeThrough.stream().filter(item -> refracts(item.material())).count();
        if (glasses > 0 && glassShader == null) {
            glassShader = ShaderLibrary.loadGlassSceneShader(shaderName);
            assignTextureUnits(glassShader);
            Refraction.assignTextureUnits(glassShader);
        }

        target.bind();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        beginMeshes(scene, viewProjection);
        // The shader multiplies colour by opacity itself, so that glass keeps its full highlights.
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        boolean copied = false;
        for (MeshItem item : seeThrough) {
            boolean doubleSided = item.material().doubleSided();
            if (!refracts(item.material())) {
                GL11.glDepthMask(false); // transparent surfaces don't hide what is behind them
                if (doubleSided) {
                    draw(item, GL11.GL_FRONT); // the far side first
                }
                draw(item, GL11.GL_BACK);
                continue;
            }
            boolean fresh = glasses-- <= MAX_PICTURE_COPIES;
            if (fresh || !copied) {
                refraction.copyPicture(target);
                copied = true;
            }
            boolean solid = refraction.isSolid(item.mesh());
            if (solid) {
                setFrontFace(item);
                refraction.drawBackFaces(item, target, viewProjection, camera);
            }
            target.bind();
            GL11.glDepthMask(true); // depth of field and the edit overlay need to know where glass is
            if (!solid && doubleSided) {
                drawGlass(item, GL11.GL_FRONT, target, camera, false);
                if (fresh) {
                    refraction.copyPicture(target); // the near side of a vase shows the far one
                    target.bind();
                }
            }
            drawGlass(item, GL11.GL_BACK, target, camera, solid);
        }
        refraction.finish();
        endMeshes();
    }

    private static float[] viewProjection(CameraSnapshot camera, RenderTarget target) {
        return Matrix4f.multiply(camera.projectionMatrix(target.aspectRatio()), camera.viewMatrix());
    }

    /** Whether the object is drawn with what is behind it bent through it; the debug view does not. */
    private boolean refracts(MaterialData material) {
        return ShaderLibrary.DEFAULT_SCENE_SHADER.equals(shaderName)
                && (material.nodes() == null ? MaterialBinder.isTransmissive(material)
                        : nodeMaterials.isTransmissive(material));
    }

    private void beginMeshes(SceneSnapshot scene, float[] viewProjection) {
        CameraSnapshot camera = scene.camera();
        // Every program that draws in this pass, the plain ones and those of node materials, needs these.
        Consumer<ShaderProgram> frameUniforms = program -> {
            program.setMat4("uViewProjection", viewProjection);
            program.setVec3("uCameraPosition", camera.position());
            program.setVec3("uNodeCameraPosition", camera.position());
            LightUniforms.set(program, scene.lights(), shadows);
            shadows.bind(program, camera);
            environment.bind(program, scene.environment());
        };
        for (ShaderProgram program : Arrays.asList(shader, simpleShader, glassShader)) {
            if (program != null) {
                program.use();
                frameUniforms.accept(program);
            }
        }
        nodeMaterials.beginPass(NodeMaterials.Pass.SCENE, frameUniforms);
    }

    /** Leaves clean state for the next pass. */
    private void endMeshes() {
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glFrontFace(GL11.GL_CCW);
        GL11.glDepthMask(true);
        MaterialBinder.unbind();
        nodeMaterials.unbind();
        ShadowMaps.unbind();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private void drawGlass(MeshItem item, int culled, RenderTarget target, CameraSnapshot camera, boolean solid) {
        ShaderProgram program = use(item, glassShader);
        refraction.bind(program, target, camera, solid);
        drawMesh(item, culled, program);
    }

    private void draw(MeshItem item, int culled) {
        drawMesh(item, culled, use(item, MaterialBinder.isSimple(item.material()) ? simpleShader : shader));
    }

    /** Puts the program of the item's material in use: that of its node graph, or else {@code plain}. */
    private ShaderProgram use(MeshItem item, ShaderProgram plain) {
        ShaderProgram program = nodeMaterials.program(item.material()); // null: no graph, or it does not compile
        if (program == null) {
            plain.use();
            materials.bind(plain, item.material());
            return plain;
        }
        nodeMaterials.bind(program, item.material());
        return program;
    }

    /** A mirroring transform turns the triangles around. */
    private static void setFrontFace(MeshItem item) {
        GL11.glFrontFace(Matrix4f.isMirroring(item.modelMatrix()) ? GL11.GL_CW : GL11.GL_CCW);
    }

    /** @param culled {@code GL_BACK}, {@code GL_FRONT} or {@link #NO_CULLING}: the side of the triangles to skip */
    private void drawMesh(MeshItem item, int culled, ShaderProgram program) {
        setFrontFace(item);
        if (culled == NO_CULLING) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        } else {
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glCullFace(culled);
        }
        program.setMat4("uModel", item.modelMatrix());
        resources.mesh(item.mesh()).draw();
    }

    /** Called once at the end of every frame, on the render thread. */
    void endFrame() {
        nodeMaterials.endFrame();
        refraction.endFrame();
    }

    /** Distance from the eye to the centre of the item's bounding sphere. */
    private static float distance(Vector3f eye, MeshItem item) {
        return Matrix4f.transformPoint(item.modelMatrix(), item.mesh().boundsCenter()).subtract(eye).length();
    }

    private static void assignTextureUnits(ShaderProgram program) {
        MaterialBinder.assignTextureUnits(program);
        ShadowMaps.assignTextureUnits(program);
        EnvironmentPass.assignTextureUnits(program);
    }

    private void closeGlassShader() {
        if (glassShader != null) {
            glassShader.close();
            glassShader = null;
        }
    }

    @Override
    public void close() {
        shader.close();
        simpleShader.close();
        closeGlassShader();
        refraction.close();
        nodeMaterials.close();
        shadows.close();
        environment.close();
    }
}
