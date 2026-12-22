package com.simplerender.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Rgba;
import com.simplerender.math.Vector3f;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ParticleSystemTest {
    private static final int Y = 1;

    /** 100 particles per second fly straight up at 1 unit/s for 10 s; nothing else acts on them. */
    private static final EmitterSettings PLAIN = new EmitterSettings(EmitterSettings.Shape.POINT, Vector3f.ZERO, 0.0f,
            100.0f, 100_000, 10.0f, 0.0f, 1.0f, 0.0f, 0.0f, Vector3f.ZERO, 0.0f, 0.0f, 0.1f, 0.1f, 0.0f,
            new Rgba(1, 1, 1, 1), new Rgba(1, 1, 1, 1), new Rgba(1, 1, 1, 1), 1.0f, EmitterSettings.Look.SOFT,
            EmitterSettings.Blend.NORMAL, false, 0.0f, 0.0f);

    private final ParticleSystem system = new ParticleSystem(new SplittableRandom(1));
    private final float[] matrix = Matrix4f.identity();

    @ParameterizedTest
    @ValueSource(ints = { 10, 60, 1000 })
    void emitsTheSameNumberAtEveryFrameRate(int fps) {
        for (int frame = 0; frame < 2 * fps; frame++) {
            system.update(1.0f / fps, PLAIN, matrix);
        }
        assertEquals(200, system.snapshot().count(), 1);
    }

    @ParameterizedTest
    @ValueSource(ints = { 30, 144 })
    void aBallDroppedOnTheFloorBouncesBackToItsHeight(int fps) {
        // One particle of size 0.1 falls from y = 3 onto a floor at y = 1 and loses no energy.
        EmitterSettings ball = PLAIN.with(s -> {
            s.rate = 1000.0f;
            s.maxParticles = 1;
            s.lifetime = 1000.0f;
            s.speed = 0.0f;
            s.gravity = 10.0f;
            s.floorCollision = true;
            s.floorHeight = 1.0f;
            s.bounce = 1.0f;
        });
        float[] from = Matrix4f.compose(new Vector3f(0, 3, 0), Vector3f.ZERO, Vector3f.ONE);
        for (int frame = 0; frame < 40 * fps; frame++) {
            system.update(1.0f / fps, ball, from);
        }
        double highest = 0.0;
        for (int frame = 0; frame < 2 * fps; frame++) {
            system.update(1.0f / fps, ball, from);
            highest = Math.max(highest, system.snapshot().data()[Y]);
        }
        assertEquals(3.0, highest, 0.1);
    }
}
