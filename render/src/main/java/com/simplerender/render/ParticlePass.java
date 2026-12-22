package com.simplerender.render;

import com.simplerender.math.Vector3f;
import com.simplerender.particle.EmitterSettings;
import com.simplerender.particle.ParticleBatch;
import com.simplerender.render.gl.InstancedQuads;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.lwjgl.opengl.GL11;

/**
 * Draws all particles over the finished scene, into the same HDR target. The shader compares them
 * with the depth image itself, so that it can also fade them out where they touch a surface.
 */
final class ParticlePass implements AutoCloseable {
    private static final int DEPTH_UNIT = 7;
    private static final int FLOATS = ParticleBatch.FLOATS_PER_PARTICLE;

    /** The particles of one emitter and their average distance from the camera. */
    private record Cloud(ParticleBatch batch, float distance) {
    }

    private final ShaderProgram shader = ShaderLibrary.load("particle.vert", "particle.frag");
    private final InstancedQuads quads = new InstancedQuads(4, 4, 4, 1); // the layout of ParticleBatch.data
    private long[] order = new long[0];

    void render(SceneSnapshot scene, RenderTarget target) {
        CameraSnapshot camera = scene.camera();
        List<Cloud> farToNear = scene.particles().stream()
                .filter(batch -> batch.count() > 0)
                .map(batch -> new Cloud(batch, averageDistance(batch, camera)))
                .sorted(Comparator.comparingDouble(Cloud::distance).reversed())
                .toList();
        if (farToNear.isEmpty()) {
            return;
        }
        float[] projection = camera.projectionMatrix(target.aspectRatio());
        shader.use();
        shader.setMat4("uView", camera.viewMatrix());
        shader.setMat4("uProjection", projection);
        shader.setFloat("uPixelSize", 2.0f / (projection[5] * target.height()));
        shader.setInt("uSceneDepth", DEPTH_UNIT);

        target.bindWithoutDepth();
        target.bindDepthTexture(DEPTH_UNIT);
        GL11.glEnable(GL11.GL_BLEND);
        farToNear.forEach(cloud -> draw(cloud.batch(), camera));
        GL11.glDisable(GL11.GL_BLEND);
        RenderTarget.unbindTexture(DEPTH_UNIT);
    }

    private void draw(ParticleBatch batch, CameraSnapshot camera) {
        FloatBuffer instances = quads.begin(batch.count());
        if (batch.settings().blend() == EmitterSettings.Blend.ADDITIVE) {
            instances.put(batch.data()); // the order makes no difference to a sum
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        } else {
            putFarToNear(batch, camera, instances);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
        shader.setInt("uLook", batch.settings().look().ordinal());
        quads.draw();
    }

    private void putFarToNear(ParticleBatch batch, CameraSnapshot camera, FloatBuffer out) {
        int count = batch.count();
        if (order.length < count) {
            order = new long[count + count / 2];
        }
        for (int i = 0; i < count; i++) {
            // Distance in the upper half and index in the lower half: sorting the numbers sorts by distance.
            order[i] = (long) Float.floatToIntBits(distance(batch, i, camera)) << 32 | i;
        }
        Arrays.sort(order, 0, count);
        for (int i = count - 1; i >= 0; i--) {
            out.put(batch.data(), (int) order[i] * FLOATS, FLOATS);
        }
    }

    private static float averageDistance(ParticleBatch batch, CameraSnapshot camera) {
        double sum = 0.0;
        for (int i = 0; i < batch.count(); i++) {
            sum += distance(batch, i, camera);
        }
        return (float) (sum / batch.count());
    }

    /** Distance of a particle from the camera, measured straight ahead; negative behind it. */
    private static float distance(ParticleBatch batch, int particle, CameraSnapshot camera) {
        Vector3f eye = camera.position();
        Vector3f forward = camera.forward();
        float[] data = batch.data();
        int p = particle * FLOATS;
        return (data[p] - eye.x()) * forward.x() + (data[p + 1] - eye.y()) * forward.y()
                + (data[p + 2] - eye.z()) * forward.z();
    }

    @Override
    public void close() {
        shader.close();
        quads.close();
    }
}
