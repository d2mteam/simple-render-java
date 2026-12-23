package com.simplerender.render;

import com.simplerender.asset.MaterialData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the environment and every visible mesh with lighting into an HDR colour + depth target.
 * Shadow maps and the maps for the environment's light are made first; the shaders for the
 * lighting itself are {@code lighting.glsl}, {@code shadow.glsl} and {@code environment.glsl}.
 */
final class ScenePass implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(ScenePass.class);

    private static final int NO_CULLING = 0;

    private final GpuResourceCache resources;
    private final MaterialBinder materials;
    private final NodeMaterials nodeMaterials;
    private final FrustumCuller culler = new FrustumCuller();
    private final ShadowMaps shadows;
    private final EnvironmentPass environment = new EnvironmentPass();
    private ShaderProgram shader;
    private ShaderProgram simpleShader; // the same for materials that MaterialBinder.isSimple, but faster
    private String shaderName;

    ScenePass(GpuResourceCache resources, String shaderName) {
        this.resources = resources;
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
        shader = next;
        simpleShader = nextSimple;
        shaderName = resolved;
        for (ShaderProgram program : List.of(shader, simpleShader)) {
            MaterialBinder.assignTextureUnits(program);
            ShadowMaps.assignTextureUnits(program);
            EnvironmentPass.assignTextureUnits(program);
        }
        nodeMaterials.setSceneShader(resolved + ".frag", program -> {
            ShadowMaps.assignTextureUnits(program);
            EnvironmentPass.assignTextureUnits(program);
        });
    }

    void render(SceneSnapshot scene, RenderTarget target) {
        CameraSnapshot camera = scene.camera();
        float[] view = camera.viewMatrix();
        float[] projection = camera.projectionMatrix(target.aspectRatio());
        float[] viewProjection = Matrix4f.multiply(projection, view);

        // These two draw into maps of their own first; then the scene is drawn.
        shadows.render(scene, target.aspectRatio());
        environment.update(scene.environment());

        target.bind();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true); // must be on for glClear to clear depth
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        environment.drawBackground(scene.environment(), camera, target.aspectRatio());

        culler.update(viewProjection);
        // Every program that draws in this pass, the plain ones and those of node materials, needs these.
        Consumer<ShaderProgram> frameUniforms = program -> {
            program.setMat4("uViewProjection", viewProjection);
            program.setVec3("uCameraPosition", camera.position());
            program.setVec3("uNodeCameraPosition", camera.position());
            LightUniforms.set(program, scene.lights(), shadows);
            shadows.bind(program, camera);
            environment.bind(program, scene.environment());
        };
        for (ShaderProgram program : List.of(shader, simpleShader)) {
            program.use();
            frameUniforms.accept(program);
        }
        nodeMaterials.beginPass(NodeMaterials.Pass.SCENE, frameUniforms);

        // Opaque (and alpha-masked) objects first, in scene order. Then transparent objects from
        // far to near, so each one blends over whatever is already behind it.
        List<MeshItem> opaque = new ArrayList<>();
        List<MeshItem> transparent = new ArrayList<>();
        for (MeshItem item : scene.meshes()) {
            if (culler.isVisible(item.mesh(), item.modelMatrix())) {
                boolean blended = item.material().alphaMode() == MaterialData.AlphaMode.BLEND;
                (blended ? transparent : opaque).add(item);
            }
        }
        Vector3f eye = camera.position();
        transparent.sort(Comparator.comparingDouble((MeshItem item) -> distance(eye, item)).reversed());
        opaque.forEach(item -> draw(item, item.material().doubleSided() ? NO_CULLING : GL11.GL_BACK));

        // The shader multiplies colour by opacity itself, so that glass keeps its full highlights.
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(false); // transparent surfaces don't hide what is behind them
        for (MeshItem item : transparent) {
            if (item.material().doubleSided()) {
                draw(item, GL11.GL_FRONT); // the far side first
            }
            draw(item, GL11.GL_BACK);
        }

        // Leave clean state for the next pass.
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glFrontFace(GL11.GL_CCW);
        GL11.glDepthMask(true);
        MaterialBinder.unbind();
        nodeMaterials.unbind();
        ShadowMaps.unbind();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    /** @param culled {@code GL_BACK}, {@code GL_FRONT} or {@link #NO_CULLING}: the side of the triangles to skip */
    private void draw(MeshItem item, int culled) {
        // A mirroring transform turns the triangles around.
        GL11.glFrontFace(isMirrored(item.modelMatrix()) ? GL11.GL_CW : GL11.GL_CCW);
        if (culled == NO_CULLING) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        } else {
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glCullFace(culled);
        }
        ShaderProgram program = nodeMaterials.program(item.material()); // null: no graph, or it does not compile
        if (program == null) {
            program = MaterialBinder.isSimple(item.material()) ? simpleShader : shader;
            program.use();
            materials.bind(program, item.material());
        } else {
            nodeMaterials.bind(program, item.material());
        }
        program.setMat4("uModel", item.modelMatrix());
        resources.mesh(item.mesh()).draw();
    }

    /** Called once at the end of every frame, on the render thread. */
    void endFrame() {
        nodeMaterials.endFrame();
    }

    private static boolean isMirrored(float[] m) {
        float determinant = m[0] * (m[5] * m[10] - m[6] * m[9])
                - m[4] * (m[1] * m[10] - m[2] * m[9])
                + m[8] * (m[1] * m[6] - m[2] * m[5]);
        return determinant < 0;
    }

    /** Distance from the eye to the centre of the item's bounding sphere. */
    private static float distance(Vector3f eye, MeshItem item) {
        return Matrix4f.transformPoint(item.modelMatrix(), item.mesh().boundsCenter()).subtract(eye).length();
    }

    @Override
    public void close() {
        shader.close();
        simpleShader.close();
        nodeMaterials.close();
        shadows.close();
        environment.close();
    }
}
