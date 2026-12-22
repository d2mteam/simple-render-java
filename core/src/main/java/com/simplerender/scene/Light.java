package com.simplerender.scene;

import com.simplerender.math.Vector3f;
import java.util.function.Consumer;

/**
 * Settings of a light. Its position and direction come from the {@link SceneObject} that holds
 * it: an unrotated light shines straight down (local -Y). An {@code AREA} light is a rectangle in
 * the object's local XZ plane that shines on one side only, along local -Y; the object's scale
 * stretches it.
 *
 * <p>Brightness is measured as the brightness of a white matte surface that faces the light, so
 * {@code intensity} 1 makes such a surface show the colour 1.0 (before tone mapping).
 *
 * @param color             linear RGB
 * @param intensity         {@code SUN}: that brightness, the same everywhere. {@code POINT} and
 *                          {@code SPOT}: that brightness at 1 unit distance; it falls off with the
 *                          square of the distance, so at 3 units it is a ninth. {@code AREA}: as
 *                          {@code POINT} for a surface far away, so a larger lamp gives the same
 *                          light, only softer, while the lamp itself gets less bright.
 * @param range             distance at which the light has faded to zero (not used by {@code SUN})
 * @param innerAngleDegrees {@code SPOT}: half angle of the cone with full brightness
 * @param outerAngleDegrees {@code SPOT}: half angle at which the light reaches zero
 * @param width             {@code AREA}: size along the object's local X axis
 * @param height            {@code AREA}: size along the object's local Z axis
 * @param castsShadow       only the first 24 shadow maps fit: a {@code SUN} uses 4, a {@code POINT}
 *                          light 6, other lights 1; the lights after that cast no shadow
 * @param shadowSoftness    0 = sharp shadow edges, 1 = very soft; for an {@code AREA} light, 0.5 is the
 *                          blur the size of the lamp really makes
 */
public record Light(
        Type type,
        Vector3f color,
        float intensity,
        float range,
        float innerAngleDegrees,
        float outerAngleDegrees,
        float width,
        float height,
        boolean castsShadow,
        float shadowSoftness) {

    /** The ordinal is the light type constant used by the shaders. */
    public enum Type {
        /** Parallel light from infinitely far away; only the direction matters. */
        SUN,
        /** Shines in all directions from one point. */
        POINT,
        /** A cone. */
        SPOT,
        /** A glowing rectangle. */
        AREA
    }

    /** Good starting settings for each type. */
    public static Light defaults(Type type) {
        float intensity = type == Type.SUN ? 1.5f : 8.0f;
        return new Light(type, Vector3f.ONE, intensity, 25.0f, 20.0f, 30.0f, 2.0f, 2.0f, true, 0.3f);
    }

    /** Copy with some values changed: {@code light.with(d -> d.intensity = 5)}. */
    public Light with(Consumer<Draft> change) {
        Draft draft = new Draft(this);
        change.accept(draft);
        return new Light(draft.type, draft.color, draft.intensity, draft.range, draft.innerAngleDegrees,
                draft.outerAngleDegrees, draft.width, draft.height, draft.castsShadow, draft.shadowSoftness);
    }

    /** Editable copy used by {@link #with}. */
    public static final class Draft {
        public Type type;
        public Vector3f color;
        public float intensity;
        public float range;
        public float innerAngleDegrees;
        public float outerAngleDegrees;
        public float width;
        public float height;
        public boolean castsShadow;
        public float shadowSoftness;

        private Draft(Light light) {
            type = light.type;
            color = light.color;
            intensity = light.intensity;
            range = light.range;
            innerAngleDegrees = light.innerAngleDegrees;
            outerAngleDegrees = light.outerAngleDegrees;
            width = light.width;
            height = light.height;
            castsShadow = light.castsShadow;
            shadowSoftness = light.shadowSoftness;
        }
    }
}
