package com.simplerender.render;

import com.simplerender.asset.MeshData;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.RenderTargetPool;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import java.util.List;
import org.lwjgl.opengl.GL11;

/**
 * What a shader needs to show what is behind a transmissive surface (see {@code transmission.glsl}): a copy of
 * the picture drawn so far, and for a solid an image of its back faces, where the light leaves it again.
 */
final class Refraction implements AutoCloseable {
    /** Texture units beyond those of materials, shadows, the environment and uploads. */
    private static final int COLOR_UNIT = 32;
    private static final int DEPTH_UNIT = 33;
    private static final int BACK_UNIT = 34;

    private final GpuResourceCache resources;
    private final RenderTargetPool pool;
    private final ShaderProgram backShader = ShaderLibrary.load("mesh.vert", "back_face.frag");
    private final IdleCache<Object, Boolean> solids = // by mesh, or by what stays the same of an animated one
            new IdleCache<>(null, closed -> { }, closed -> 0, Long.MAX_VALUE);
    private RenderTarget copy;      // borrowed for the frame
    private RenderTarget backFaces; // likewise

    Refraction(GpuResourceCache resources, RenderTargetPool pool) {
        this.resources = resources;
        this.pool = pool;
    }

    /** Call once after compiling a shader that includes {@code transmission.glsl}. */
    static void assignTextureUnits(ShaderProgram shader) {
        shader.use();
        shader.setInt("uSceneColor", COLOR_UNIT);
        shader.setInt("uSceneDepthCopy", DEPTH_UNIT);
        shader.setInt("uBackFaces", BACK_UNIT);
    }

    /** Takes the picture as it is now for the surfaces that are drawn next. */
    void copyPicture(RenderTarget scene) {
        if (copy == null) {
            copy = pool.borrow(RenderTarget.Format.HDR_DEPTH_MIPMAPS, scene.width(), scene.height());
        }
        copy.copyFrom(scene);
        copy.generateMipmaps(COLOR_UNIT);
    }

    /**
     * Whether light goes into the mesh and comes out again, because it encloses a space. Else it is a thin
     * sheet, such as a window pane or a vase that is open at the top.
     */
    boolean isSolid(MeshData mesh) {
        return solids.get(mesh.key() != null ? mesh.key() : mesh, key -> isClosed(mesh));
    }

    /**
     * Draws the nearest back face of a solid into an image of its own. Leaves that image's framebuffer bound.
     * {@code glFrontFace} is up to the caller.
     */
    void drawBackFaces(MeshItem item, RenderTarget scene, float[] viewProjection, CameraSnapshot camera) {
        if (backFaces == null) {
            backFaces = pool.borrow(RenderTarget.Format.HDR_DEPTH, scene.width(), scene.height());
        }
        backFaces.bind();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(true);
        GL11.glClearColor(0, 0, 0, 0);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_FRONT);
        backShader.use();
        backShader.setMat4("uViewProjection", viewProjection);
        backShader.setMat4("uModel", item.modelMatrix());
        backShader.setVec3("uCameraPosition", camera.position());
        resources.mesh(item.mesh()).draw();
        GL11.glEnable(GL11.GL_BLEND);
    }

    /** Sets everything {@code transmission.glsl} needs for one surface. {@code shader} must be in use. */
    void bind(ShaderProgram shader, RenderTarget scene, CameraSnapshot camera, boolean solid) {
        float[] projection = camera.projectionMatrix(scene.aspectRatio());
        shader.setVec2("uDepthTerms", projection[10], projection[14]);
        shader.setFloat("uFocalLength", 0.5f * projection[5] * scene.height());
        shader.setInt("uSolid", solid ? 1 : 0);
        // Bound only here: an image that the pool makes would take the place of one on the active unit.
        copy.bindColorTexture(COLOR_UNIT);
        copy.bindDepthTexture(DEPTH_UNIT);
        if (solid) {
            backFaces.bindColorTexture(BACK_UNIT);
        }
    }

    /** Call when everything see-through is drawn: no image stays bound, and the pool may take them back. */
    void finish() {
        for (int unit : List.of(COLOR_UNIT, DEPTH_UNIT, BACK_UNIT)) {
            RenderTarget.unbindTexture(unit);
        }
        copy = null;
        backFaces = null;
    }

    void endFrame() {
        solids.endFrame();
    }

    /**
     * Whether every edge is shared by two (or four, ...) triangles; vertices at one place count as one. To find out
     * quickly, every edge gets a number that looks random. In the xor of all of them, those of shared edges cancel
     * each other out.
     */
    static boolean isClosed(MeshData mesh) {
        float[] positions = mesh.positions();
        float grid = Math.max(mesh.boundsRadius(), 1e-6f) * 1e-5f;
        long[] places = new long[positions.length / 3];
        for (int i = 0; i < places.length; i++) {
            long x = scrambled(Math.round(positions[i * 3] / grid));
            long y = scrambled(x + Math.round(positions[i * 3 + 1] / grid));
            places[i] = scrambled(y + Math.round(positions[i * 3 + 2] / grid));
        }
        int[] indices = mesh.indices();
        long unshared = 0;
        boolean hasArea = false;
        for (int i = 0; i + 2 < indices.length; i += 3) {
            long a = places[indices[i]];
            long b = places[indices[i + 1]];
            long c = places[indices[i + 2]];
            if (a != b && b != c && c != a) {
                unshared ^= scrambled(a + b) ^ scrambled(b + c) ^ scrambled(c + a);
                hasArea = true;
            }
        }
        return hasArea && unshared == 0;
    }

    /** Another number for each number, without any visible order (SplitMix64). */
    private static long scrambled(long number) {
        long x = (number ^ number >>> 30) * 0xBF58476D1CE4E5B9L;
        x = (x ^ x >>> 27) * 0x94D049BB133111EBL;
        return x ^ x >>> 31;
    }

    @Override
    public void close() {
        backShader.close();
        solids.close();
    }
}
