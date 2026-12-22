package com.simplerender.render;

import com.simplerender.asset.HdrImage;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.FullscreenQuad;
import com.simplerender.render.gl.HdrCubemap;
import com.simplerender.render.gl.HdrTexture;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.Environment;
import org.lwjgl.opengl.GL11;

/**
 * Draws the environment behind the scene and turns it into the maps that light the scene: one with
 * the average light from each direction (for diffuse surfaces) and one that is blurrier on each
 * mipmap level (for glossy surfaces of growing roughness). The maps are made again only when the
 * environment changes, which takes little enough time to do it while a slider moves.
 */
final class EnvironmentPass implements AutoCloseable {
    /** Texture units of the maps, for {@code environment.glsl}. */
    private static final int IRRADIANCE_UNIT = 9;
    private static final int SPECULAR_UNIT = 10;
    private static final int SOURCE_UNIT = 1;
    private static final int SOURCE_SIZE = 256;
    private static final int SPECULAR_LEVELS = 7;
    private static final int IRRADIANCE_SIZE = 32;
    private static final float MAX_RADIANCE = 32.0f;

    /** For each face of a cube map, in OpenGL's order: where it looks, and where s and t grow. */
    private static final Vector3f[][] FACES = {
            { new Vector3f(1, 0, 0), new Vector3f(0, 0, -1), new Vector3f(0, -1, 0) },
            { new Vector3f(-1, 0, 0), new Vector3f(0, 0, 1), new Vector3f(0, -1, 0) },
            { new Vector3f(0, 1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1) },
            { new Vector3f(0, -1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, -1) },
            { new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), new Vector3f(0, -1, 0) },
            { new Vector3f(0, 0, -1), new Vector3f(-1, 0, 0), new Vector3f(0, -1, 0) },
    };

    private final FullscreenQuad quad = new FullscreenQuad();
    private final ShaderProgram background = ShaderLibrary.loadScreenShader("background.frag");
    private final ShaderProgram sourceShader = ShaderLibrary.loadScreenShader("env_source.frag");
    private final ShaderProgram irradianceShader = ShaderLibrary.loadScreenShader("env_irradiance.frag");
    private final ShaderProgram specularShader = ShaderLibrary.loadScreenShader("env_specular.frag");
    /** The environment as it is, with mipmaps: the specular map is blurred from this. */
    private final HdrCubemap source = new HdrCubemap(SOURCE_SIZE, 9);
    private final HdrCubemap specular = new HdrCubemap(SOURCE_SIZE, SPECULAR_LEVELS);
    private final HdrCubemap irradiance = new HdrCubemap(IRRADIANCE_SIZE, 1);
    private HdrTexture hdriTexture;
    private HdrImage hdriImage;
    private int framesWithoutImage; // frames in a row whose environment was not an image
    private Environment baked; // what the maps show, without the intensity

    /**
     * Makes the maps match {@code environment}. Leaves a framebuffer of its own bound. An image that
     * is no longer used is kept for {@link IdleCache#MAX_IDLE_FRAMES} frames, so that switching back
     * and forth does not upload it every time, and then deleted.
     */
    void update(Environment environment) {
        if (environment.kind() == Environment.Kind.HDRI) {
            framesWithoutImage = 0;
            if (environment.hdri() != hdriImage) {
                closeImage();
                hdriImage = environment.hdri();
                hdriTexture = hdriImage == null ? null : new HdrTexture(hdriImage);
            }
        } else if (hdriTexture != null && ++framesWithoutImage > IdleCache.MAX_IDLE_FRAMES) {
            closeImage();
        }
        Environment key = environment.with(e -> e.intensity = 1.0f);
        if (key.equals(baked)) {
            return;
        }
        baked = key;
        GL11.glDisable(GL11.GL_DEPTH_TEST);

        sourceShader.use();
        describe(sourceShader, environment);
        sourceShader.setFloat("uMaxRadiance", MAX_RADIANCE);
        drawFaces(source, 0, sourceShader);
        source.generateMipmaps();

        source.bind(SOURCE_UNIT);
        irradianceShader.use();
        irradianceShader.setInt("uSource", SOURCE_UNIT);
        drawFaces(irradiance, 0, irradianceShader);

        specularShader.use();
        specularShader.setInt("uSource", SOURCE_UNIT);
        specularShader.setFloat("uSourceSize", SOURCE_SIZE);
        for (int level = 0; level < SPECULAR_LEVELS; level++) {
            float roughness = (float) level / (SPECULAR_LEVELS - 1);
            specularShader.setFloat("uRoughness", roughness);
            specularShader.setInt("uSamples", 32 + (int) (96 * roughness)); // narrow lobes need fewer
            drawFaces(specular, level, specularShader);
        }
    }

    /** Draws the environment over the whole target. Depth is neither tested nor written. */
    void drawBackground(Environment environment, CameraSnapshot camera, float aspectRatio) {
        float[] viewProjection = Matrix4f.multiply(camera.projectionMatrix(aspectRatio), camera.viewMatrix());
        background.use();
        describe(background, environment);
        background.setMat4("uInverseViewProjection", Matrix4f.invert(viewProjection));
        background.setVec3("uCameraPosition", camera.position());
        background.setFloat("uIntensity", environment.intensity());
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        quad.draw();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    /** Call once after compiling a shader that includes {@code environment.glsl}. */
    static void assignTextureUnits(ShaderProgram shader) {
        shader.use();
        shader.setInt("uIrradianceMap", IRRADIANCE_UNIT);
        shader.setInt("uSpecularMap", SPECULAR_UNIT);
    }

    /** Sets everything {@code environment.glsl} needs. {@code shader} must be in use. */
    void bind(ShaderProgram shader, Environment environment) {
        irradiance.bind(IRRADIANCE_UNIT);
        specular.bind(SPECULAR_UNIT);
        shader.setFloat("uEnvironmentIntensity", environment.intensity());
        shader.setFloat("uSpecularLevels", SPECULAR_LEVELS - 1);
    }

    /** Sets the uniforms of {@code sky.glsl} and puts the image on unit 0. */
    private void describe(ShaderProgram shader, Environment environment) {
        boolean image = environment.kind() == Environment.Kind.HDRI && hdriTexture != null;
        shader.setInt("uEnvKind", image ? 2 : environment.kind() == Environment.Kind.SKY ? 1 : 0);
        shader.setVec3("uEnvColor", environment.color());
        shader.setVec3("uSunDirection", environment.sunDirection());
        shader.setFloat("uHaze", environment.haze());
        shader.setFloat("uHdriRotation", (float) Math.toRadians(environment.rotationDegrees()));
        if (image) {
            hdriTexture.bind(0);
        }
    }

    private void drawFaces(HdrCubemap target, int level, ShaderProgram shader) {
        for (int face = 0; face < FACES.length; face++) {
            target.bindFace(face, level);
            shader.setVec3("uFaceForward", FACES[face][0]);
            shader.setVec3("uFaceRight", FACES[face][1]);
            shader.setVec3("uFaceUp", FACES[face][2]);
            quad.draw();
        }
    }

    private void closeImage() {
        if (hdriTexture != null) {
            hdriTexture.close();
            hdriTexture = null;
        }
        hdriImage = null;
    }

    @Override
    public void close() {
        closeImage();
        quad.close();
        background.close();
        sourceShader.close();
        irradianceShader.close();
        specularShader.close();
        source.close();
        specular.close();
        irradiance.close();
    }
}
