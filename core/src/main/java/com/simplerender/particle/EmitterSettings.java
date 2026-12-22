package com.simplerender.particle;

import com.simplerender.math.Rgba;
import com.simplerender.math.Vector3f;
import java.util.function.Consumer;

/**
 * Everything adjustable about a particle emitter. Immutable; {@link #with} makes a changed copy.
 *
 * <p>Particles are born inside {@code shape} at the emitter's position and fly along its local
 * +Y axis. "Randomness" values run from 0 (all particles alike) to 1 (varies between nothing
 * and double).
 *
 * @param shapeSize      {@code SPHERE}, {@code DISC}: x is the radius; {@code BOX}: half the size on
 *                       each axis; not used by {@code POINT}
 * @param spreadDegrees  half angle of the cone the particles fly out in; 180 = every direction
 * @param rate           particles born per second
 * @param maxParticles   no new ones are born while this many are alive
 * @param lifetime       seconds a particle lives
 * @param speed          initial speed, units per second
 * @param gravity        downward acceleration, units per second²; negative makes particles rise
 * @param wind           velocity of the air; how quickly particles take it on depends on {@code drag}
 * @param drag           air resistance per second; 0 = none (then wind has no effect)
 * @param turbulence     strength of random swirling, units per second²
 * @param startSize      diameter at birth, in world units
 * @param endSize        diameter at death
 * @param startColor     colour at birth, blends to {@code middleColor} at half the lifetime
 * @param endColor       colour at death
 * @param brightness     multiplies the colour; values above 1 glow when bloom is on
 * @param floorCollision whether particles bounce on a horizontal floor
 * @param floorHeight    height (Y) of that floor in the world
 * @param bounce         speed kept after hitting the floor; 0 = stays on it, 1 = bounces for ever
 */
public record EmitterSettings(
        Shape shape,
        Vector3f shapeSize,
        float spreadDegrees,
        float rate,
        int maxParticles,
        float lifetime,
        float lifetimeRandomness,
        float speed,
        float speedRandomness,
        float gravity,
        Vector3f wind,
        float drag,
        float turbulence,
        float startSize,
        float endSize,
        float sizeRandomness,
        Rgba startColor,
        Rgba middleColor,
        Rgba endColor,
        float brightness,
        Look look,
        Blend blend,
        boolean floorCollision,
        float floorHeight,
        float bounce) {

    /** Where particles are born. */
    public enum Shape {
        POINT,
        SPHERE,
        BOX,
        /** Flat circle facing the emitter's +Y axis. */
        DISC
    }

    /** What one particle looks like. */
    public enum Look {
        /** Soft round glow. */
        SOFT,
        /** Cloudy puff. */
        SMOKE,
        /** Thin line stretched along the direction of flight. */
        STREAK,
        /** Crisp round dot. */
        FLAKE
    }

    /** How particles are drawn over what is behind them. */
    public enum Blend {
        /** Covers what is behind (smoke, snow). */
        NORMAL,
        /** Adds light (fire, sparks). */
        ADDITIVE
    }

    /** Copy with some values changed: {@code settings.with(d -> d.rate = 50)}. */
    public EmitterSettings with(Consumer<Draft> change) {
        Draft draft = new Draft(this);
        change.accept(draft);
        return new EmitterSettings(draft.shape, draft.shapeSize, draft.spreadDegrees, draft.rate, draft.maxParticles,
                draft.lifetime, draft.lifetimeRandomness, draft.speed, draft.speedRandomness, draft.gravity,
                draft.wind, draft.drag, draft.turbulence, draft.startSize, draft.endSize, draft.sizeRandomness,
                draft.startColor, draft.middleColor, draft.endColor, draft.brightness, draft.look, draft.blend,
                draft.floorCollision, draft.floorHeight, draft.bounce);
    }

    /** Editable copy used by {@link #with}. */
    public static final class Draft {
        public Shape shape;
        public Vector3f shapeSize;
        public float spreadDegrees;
        public float rate;
        public int maxParticles;
        public float lifetime;
        public float lifetimeRandomness;
        public float speed;
        public float speedRandomness;
        public float gravity;
        public Vector3f wind;
        public float drag;
        public float turbulence;
        public float startSize;
        public float endSize;
        public float sizeRandomness;
        public Rgba startColor;
        public Rgba middleColor;
        public Rgba endColor;
        public float brightness;
        public Look look;
        public Blend blend;
        public boolean floorCollision;
        public float floorHeight;
        public float bounce;

        private Draft(EmitterSettings s) {
            shape = s.shape;
            shapeSize = s.shapeSize;
            spreadDegrees = s.spreadDegrees;
            rate = s.rate;
            maxParticles = s.maxParticles;
            lifetime = s.lifetime;
            lifetimeRandomness = s.lifetimeRandomness;
            speed = s.speed;
            speedRandomness = s.speedRandomness;
            gravity = s.gravity;
            wind = s.wind;
            drag = s.drag;
            turbulence = s.turbulence;
            startSize = s.startSize;
            endSize = s.endSize;
            sizeRandomness = s.sizeRandomness;
            startColor = s.startColor;
            middleColor = s.middleColor;
            endColor = s.endColor;
            brightness = s.brightness;
            look = s.look;
            blend = s.blend;
            floorCollision = s.floorCollision;
            floorHeight = s.floorHeight;
            bounce = s.bounce;
        }
    }
}
