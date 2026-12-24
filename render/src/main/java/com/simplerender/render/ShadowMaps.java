package com.simplerender.render;

import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.DepthTextureArray;
import com.simplerender.render.gl.GpuSampler;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.SceneSnapshot.LightItem;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the depth of the scene as seen by each light. A point that is farther away from the light
 * than the depth stored for its direction is in shadow; {@code shadow.glsl} does that comparison.
 */
final class ShadowMaps implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(ShadowMaps.class);
    /** Same as in {@code shadow.glsl}. */
    private static final int MAX_LAYERS = 24;
    private static final int COMPARE_UNIT = MaterialBinder.TEXTURE_UNITS;
    private static final int DEPTH_UNIT = COMPARE_UNIT + 1;

    private final GpuResourceCache resources;
    private final MaterialBinder materials;
    private final NodeMaterials nodeMaterials;
    private final ShaderProgram solidShader = ShaderLibrary.load("mesh.vert", "shadow_solid.frag");
    private final ShaderProgram cutoutShader = ShaderLibrary.load("mesh.vert", "shadow_cutout.frag");
    private final FrustumCuller culler = new FrustumCuller();
    private final List<ShadowView> views = new ArrayList<>(); // one per layer
    private final int[] firstLayers = new int[LightUniforms.MAX_LIGHTS];
    private DepthTextureArray maps = new DepthTextureArray(ShadowView.MAX_RESOLUTION, 1);
    private int framesTooLarge; // frames in a row that needed fewer layers than maps has
    private int lightsWithoutMap;

    ShadowMaps(GpuResourceCache resources, MaterialBinder materials, NodeMaterials nodeMaterials) {
        this.resources = resources;
        this.materials = materials;
        this.nodeMaterials = nodeMaterials;
        MaterialBinder.assignTextureUnits(cutoutShader);
    }

    /** Draws the maps for all lights of the scene. Leaves its own framebuffer bound. */
    void render(SceneSnapshot scene, float aspectRatio) {
        chooseViews(scene, aspectRatio);
        Vector3f eye = scene.camera().position();
        fitMaps();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        for (int layer = 0; layer < views.size(); layer++) {
            maps.beginLayer(layer, views.get(layer).resolution());
            // Not the camera's culling: something behind the camera can throw its shadow into view.
            culler.update(views.get(layer).worldToClip());
            drawCasters(scene, AlphaMode.OPAQUE, solidShader, views.get(layer), eye);
            drawCasters(scene, AlphaMode.MASK, cutoutShader, views.get(layer), eye);
        }
        MaterialBinder.unbind();
        nodeMaterials.unbind();
    }

    /** Index of the first map of a light, or -1 if it casts no shadow. */
    int firstLayer(int light) {
        return firstLayers[light];
    }

    /** Call once after compiling a shader that includes {@code shadow.glsl}. */
    static void assignTextureUnits(ShaderProgram shader) {
        shader.use();
        shader.setInt("uShadowMap", COMPARE_UNIT);
        shader.setInt("uShadowDepth", DEPTH_UNIT);
    }

    /** Sets everything {@code shadow.glsl} needs. {@code shader} must be in use. */
    void bind(ShaderProgram shader, CameraSnapshot camera) {
        maps.bindForComparison(COMPARE_UNIT);
        maps.bindPlain(DEPTH_UNIT);
        for (int layer = 0; layer < views.size(); layer++) {
            ShadowView view = views.get(layer);
            shader.setMat4("uShadowMatrix[" + layer + "]", view.worldToTexture(ShadowView.MAX_RESOLUTION));
            shader.setFloat("uShadowTexel[" + layer + "]", view.texelSize());
            shader.setFloat("uShadowBlur[" + layer + "]", view.blurRadius());
        }
        shader.setFloat("uShadowNear", ShadowView.NEAR);
        shader.setFloat("uShadowSize", ShadowView.MAX_RESOLUTION);
        shader.setVec3("uCameraForward", camera.forward());
        for (int i = 0; i < ShadowView.CASCADE_ENDS.length; i++) {
            shader.setFloat("uCascadeEnd[" + i + "]", ShadowView.CASCADE_ENDS[i] * camera.farPlane());
        }
    }

    /** Removes the sampler objects that {@link #bind} left on the texture units. */
    static void unbind() {
        GpuSampler.unbind(DEPTH_UNIT);
    }

    /**
     * Grows the maps as soon as more layers are needed, and shrinks them once fewer have been enough
     * for {@link IdleCache#MAX_IDLE_FRAMES} frames. Each layer takes 16 MiB, which would otherwise
     * stay taken after the lights are deleted.
     */
    private void fitMaps() {
        int needed = Math.max(views.size(), 1);
        framesTooLarge = needed < maps.layers() ? framesTooLarge + 1 : 0;
        if (needed > maps.layers() || framesTooLarge > IdleCache.MAX_IDLE_FRAMES) {
            maps.close();
            maps = new DepthTextureArray(ShadowView.MAX_RESOLUTION, needed);
            framesTooLarge = 0;
        }
    }

    private void chooseViews(SceneSnapshot scene, float aspectRatio) {
        views.clear();
        int skipped = 0;
        for (int i = 0; i < Math.min(scene.lights().size(), firstLayers.length); i++) {
            LightItem item = scene.lights().get(i);
            firstLayers[i] = -1;
            if (!item.light().castsShadow() || item.light().intensity() <= 0.0f) {
                continue;
            }
            List<ShadowView> needed = ShadowView.of(item, scene.camera(), aspectRatio);
            if (views.size() + needed.size() > MAX_LAYERS) {
                skipped++;
                continue;
            }
            firstLayers[i] = views.size();
            views.addAll(needed);
        }
        if (skipped > lightsWithoutMap) {
            logger.warn("{} light(s) cast no shadow, because all {} shadow maps are in use", skipped, MAX_LAYERS);
        }
        lightsWithoutMap = skipped;
    }

    private void drawCasters(SceneSnapshot scene, AlphaMode alphaMode, ShaderProgram shader, ShadowView view,
            Vector3f eye) {
        shader.use();
        shader.setMat4("uViewProjection", view.worldToClip());
        nodeMaterials.beginPass(NodeMaterials.Pass.CUTOUT, program -> {
            program.setMat4("uViewProjection", view.worldToClip());
            program.setVec3("uNodeCameraPosition", eye);
        });
        for (MeshItem item : scene.meshes()) {
            if (item.material().alphaMode() == alphaMode && !letsLightThrough(item)
                    && culler.isVisible(item.mesh(), item.modelMatrix())) {
                ShaderProgram program = shader;
                if (alphaMode == AlphaMode.MASK) {
                    ShaderProgram nodeProgram = nodeMaterials.program(item.material());
                    if (nodeProgram != null) {
                        program = nodeProgram;
                        nodeMaterials.bind(program, item.material());
                    } else {
                        shader.use();
                        materials.bind(shader, item.material());
                    }
                }
                program.setMat4("uModel", item.modelMatrix());
                resources.mesh(item.mesh()).draw();
            }
        }
    }

    /** Glass lets nearly all of the light through: a solid shadow would be much too dark, so it casts none. */
    private boolean letsLightThrough(MeshItem item) {
        return item.material().nodes() == null ? MaterialBinder.isTransmissive(item.material())
                : nodeMaterials.isTransmissive(item.material());
    }

    @Override
    public void close() {
        maps.close();
        solidShader.close();
        cutoutShader.close();
    }
}
