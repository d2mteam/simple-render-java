package com.simplerender.particle;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Rgba;
import com.simplerender.math.Vector3f;
import java.util.Arrays;
import java.util.SplittableRandom;

/**
 * Simulates the particles of one emitter on the CPU. Not thread-safe; {@code Scene} guards it.
 *
 * <p>Particles live in world space, so moving the emitter leaves the existing ones behind. Their
 * size, colour and lifetime are always taken from the current settings, so editing those also
 * changes the particles that are already flying.
 */
public final class ParticleSystem {
    /** Longer frames are split into steps of at most this many seconds. */
    private static final float MAX_STEP = 0.02f;
    /** After a stall only this many seconds are made up for. */
    private static final float MAX_FRAME = 0.25f;

    // Every particle takes STRIDE floats of the data array; these are the offsets of its values.
    private static final int POSITION = 0;
    private static final int VELOCITY = 3;
    private static final int AGE = 6; // in seconds
    private static final int LIFE_RANDOM = 7; // -1 to 1
    private static final int SIZE_RANDOM = 8; // -1 to 1
    private static final int SEED = 9; // 0 to 1
    private static final int STRIDE = 10;

    private final SplittableRandom random;
    private EmitterSettings settings;
    private float[] data = new float[0];
    private int count;
    private float birthsDue; // the part of the next particle that has built up so far, 0 to 1
    private double time;

    public ParticleSystem() {
        this(new SplittableRandom());
    }

    /** For tests: the same {@code random} always gives the same particles. */
    ParticleSystem(SplittableRandom random) {
        this.random = random;
    }

    /**
     * Advances the simulation.
     *
     * @param emitterMatrix column-major matrix from the emitter's local space to the world
     */
    public void update(float deltaSeconds, EmitterSettings settings, float[] emitterMatrix) {
        this.settings = settings;
        count = Math.clamp(settings.maxParticles(), 0, count);
        float frame = Math.min(deltaSeconds, MAX_FRAME);
        int steps = (int) Math.ceil(frame / MAX_STEP);
        for (int i = 0; i < steps; i++) {
            step(frame / steps, emitterMatrix);
        }
    }

    /** Copies the current particles for the renderer. Call after the first {@link #update}. */
    public ParticleBatch snapshot() {
        float[] out = new float[count * ParticleBatch.FLOATS_PER_PARTICLE];
        int o = 0;
        for (int p = 0; p < count * STRIDE; p += STRIDE) {
            float age = age(p);
            boolean young = age < 0.5f;
            Rgba from = young ? settings.startColor() : settings.middleColor();
            Rgba to = young ? settings.middleColor() : settings.endColor();
            float blend = young ? age * 2.0f : age * 2.0f - 1.0f;

            out[o++] = data[p + POSITION];
            out[o++] = data[p + POSITION + 1];
            out[o++] = data[p + POSITION + 2];
            out[o++] = size(p);
            out[o++] = mix(from.r(), to.r(), blend) * settings.brightness();
            out[o++] = mix(from.g(), to.g(), blend) * settings.brightness();
            out[o++] = mix(from.b(), to.b(), blend) * settings.brightness();
            out[o++] = mix(from.a(), to.a(), blend);
            out[o++] = data[p + VELOCITY];
            out[o++] = data[p + VELOCITY + 1];
            out[o++] = data[p + VELOCITY + 2];
            out[o++] = age;
            out[o++] = data[p + SEED];
        }
        return new ParticleBatch(settings, count, out);
    }

    // ---- One step ---------------------------------------------------------------------------

    private void step(float dt, float[] emitterMatrix) {
        time += dt;
        advance(0, count, dt);
        removeDead();

        float due = birthsDue + settings.rate() * dt;
        birthsDue = due - (float) Math.floor(due);
        int births = Math.min((int) due, settings.maxParticles() - count);
        for (int i = 0; i < births; i++) {
            spawn(emitterMatrix);
            // Births are spread evenly over the step, so this one has already flown for a moment.
            advance(count - 1, count, (birthsDue + i) / settings.rate());
        }
    }

    /** Moves the particles {@code from} (inclusive) to {@code to} (exclusive) and makes them older. */
    private void advance(int from, int to, float dt) {
        // Air resistance slows particles down exponentially. The exact formula, instead of many
        // small straight steps, gives the same motion at every frame rate.
        float drag = settings.drag();
        float kept = (float) Math.exp(-drag * dt); // of the speed relative to the air
        float push = drag > 0.0f ? (float) (-Math.expm1(-drag * dt) / drag) : dt; // time an acceleration acts
        float airX = settings.wind().x() * (1.0f - kept);
        float airY = settings.wind().y() * (1.0f - kept) - settings.gravity() * push;
        float airZ = settings.wind().z() * (1.0f - kept);
        float swirl = settings.turbulence() * push;

        for (int p = from * STRIDE; p < to * STRIDE; p += STRIDE) {
            if (swirl != 0.0f) {
                Turbulence.push(data, p + POSITION, p + VELOCITY, swirl, time);
            }
            float vx = data[p + VELOCITY];
            float vy = data[p + VELOCITY + 1];
            float vz = data[p + VELOCITY + 2];
            data[p + VELOCITY] = vx * kept + airX;
            data[p + VELOCITY + 1] = vy * kept + airY;
            data[p + VELOCITY + 2] = vz * kept + airZ;
            data[p + POSITION] += (vx + data[p + VELOCITY]) * 0.5f * dt;
            data[p + POSITION + 1] += (vy + data[p + VELOCITY + 1]) * 0.5f * dt;
            data[p + POSITION + 2] += (vz + data[p + VELOCITY + 2]) * 0.5f * dt;
            data[p + AGE] += dt;
            if (settings.floorCollision()) {
                collideWithFloor(p);
            }
        }
    }

    private void collideWithFloor(int p) {
        float lowest = settings.floorHeight() + size(p) * 0.5f;
        float depth = lowest - data[p + POSITION + 1];
        if (depth <= 0.0f) {
            return;
        }
        data[p + POSITION + 1] = lowest;
        float vy = data[p + VELOCITY + 1];
        if (vy < 0.0f) {
            // Bounce with the speed it had when it touched the floor. It has been falling a little
            // further since then; keeping that extra speed would make every bounce higher.
            double impactSquared = vy * vy - 2.0f * settings.gravity() * depth;
            data[p + VELOCITY] *= settings.bounce();
            data[p + VELOCITY + 1] = (float) Math.sqrt(Math.max(impactSquared, 0.0)) * settings.bounce();
            data[p + VELOCITY + 2] *= settings.bounce();
        }
    }

    private void removeDead() {
        for (int p = (count - 1) * STRIDE; p >= 0; p -= STRIDE) {
            if (data[p + AGE] >= lifetime(p)) {
                count--;
                System.arraycopy(data, count * STRIDE, data, p, STRIDE); // the last one fills the gap
            }
        }
    }

    // ---- Birth ------------------------------------------------------------------------------

    private void spawn(float[] emitterMatrix) {
        int p = count * STRIDE;
        count++;
        if (count * STRIDE > data.length) {
            data = Arrays.copyOf(data, Math.max(data.length * 2, 64 * STRIDE));
        }
        Vector3f position = Matrix4f.transformPoint(emitterMatrix, randomPointInShape());
        float speed = settings.speed() * (1.0f + settings.speedRandomness() * randomSigned());
        Vector3f velocity = turn(emitterMatrix, randomDirection(settings.spreadDegrees())).scale(speed);
        data[p + POSITION] = position.x();
        data[p + POSITION + 1] = position.y();
        data[p + POSITION + 2] = position.z();
        data[p + VELOCITY] = velocity.x();
        data[p + VELOCITY + 1] = velocity.y();
        data[p + VELOCITY + 2] = velocity.z();
        data[p + AGE] = 0.0f;
        data[p + LIFE_RANDOM] = randomSigned();
        data[p + SIZE_RANDOM] = randomSigned();
        data[p + SEED] = random.nextFloat();
    }

    /** A point of the emitter's shape in its local space; all points are equally likely. */
    private Vector3f randomPointInShape() {
        Vector3f size = settings.shapeSize();
        return switch (settings.shape()) {
            case POINT -> Vector3f.ZERO;
            case SPHERE -> randomDirection(180.0f).scale(size.x() * (float) Math.cbrt(random.nextFloat()));
            case BOX -> new Vector3f(size.x() * randomSigned(), size.y() * randomSigned(), size.z() * randomSigned());
            case DISC -> {
                double angle = random.nextDouble() * 2.0 * Math.PI;
                float radius = size.x() * (float) Math.sqrt(random.nextFloat());
                yield new Vector3f((float) Math.cos(angle) * radius, 0.0f, (float) Math.sin(angle) * radius);
            }
        };
    }

    /** Unit vector at most {@code spreadDegrees} away from +Y; all of them are equally likely. */
    private Vector3f randomDirection(float spreadDegrees) {
        double angle = random.nextDouble() * 2.0 * Math.PI;
        double y = 1.0 - random.nextDouble() * (1.0 - Math.cos(Math.toRadians(spreadDegrees)));
        double sideways = Math.sqrt(1.0 - y * y);
        return new Vector3f((float) (Math.cos(angle) * sideways), (float) y, (float) (Math.sin(angle) * sideways));
    }

    /** Rotates a direction like {@code matrix} does, but without its scale: that must not change the speed. */
    private static Vector3f turn(float[] matrix, Vector3f direction) {
        Vector3f x = new Vector3f(matrix[0], matrix[1], matrix[2]).normalize();
        Vector3f y = new Vector3f(matrix[4], matrix[5], matrix[6]).normalize();
        Vector3f z = new Vector3f(matrix[8], matrix[9], matrix[10]).normalize();
        return x.scale(direction.x()).add(y.scale(direction.y())).add(z.scale(direction.z()));
    }

    /** From -1 to 1. */
    private float randomSigned() {
        return random.nextFloat() * 2.0f - 1.0f;
    }

    // ---- Values that depend on the current settings -----------------------------------------

    private float lifetime(int p) {
        float seconds = settings.lifetime() * (1.0f + settings.lifetimeRandomness() * data[p + LIFE_RANDOM]);
        return Math.max(seconds, 0.001f);
    }

    /** From 0 at birth to 1 at death. */
    private float age(int p) {
        return Math.min(data[p + AGE] / lifetime(p), 1.0f);
    }

    /** Diameter in world units. */
    private float size(int p) {
        return mix(settings.startSize(), settings.endSize(), age(p))
                * (1.0f + settings.sizeRandomness() * data[p + SIZE_RANDOM]);
    }

    private static float mix(float from, float to, float t) {
        return from + (to - from) * t;
    }
}
