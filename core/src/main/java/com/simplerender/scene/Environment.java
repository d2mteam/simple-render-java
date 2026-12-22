package com.simplerender.scene;

import com.simplerender.asset.HdrImage;
import com.simplerender.math.Vector3f;
import java.util.function.Consumer;

/**
 * What surrounds the scene. It is the background, and it lights every object from all sides (including
 * reflections in glossy surfaces). The sun of a {@code SKY} is only drawn: it gives no light of its own,
 * so add a {@code SUN} light that shines along {@code -sunDirection()}. Very bright spots of an
 * {@code HDRI}, such as its sun, are limited when the image lights the scene, to avoid speckles.
 *
 * @param color               {@code COLOR}: the background colour (linear)
 * @param intensity           brightness of the background and of the light it gives
 * @param rotationDegrees     {@code HDRI}: turns the image around the vertical axis (counterclockwise from above)
 * @param sunElevationDegrees {@code SKY}: height of the sun, 0 = horizon, 90 = straight up
 * @param sunAzimuthDegrees   {@code SKY}: compass direction of the sun, 0 = +Z, 90 = +X
 * @param haze                {@code SKY}: 0 = clear deep blue, 1 = hazy
 * @param hdri                {@code HDRI}: the image, see {@link HdrImage}, or {@code null} until one is loaded (then
 *                            {@code color} is used instead)
 */
public record Environment(
        Kind kind,
        Vector3f color,
        float intensity,
        float rotationDegrees,
        float sunElevationDegrees,
        float sunAzimuthDegrees,
        float haze,
        HdrImage hdri) {

    public enum Kind {
        COLOR,
        SKY,
        HDRI
    }

    public static final Environment DEFAULT = new Environment(
            Kind.SKY, new Vector3f(0.05f, 0.05f, 0.05f), 1.0f, 0.0f, 40.0f, -60.0f, 0.3f, null);

    /** Unit vector from the scene towards the sky's sun. */
    public Vector3f sunDirection() {
        double elevation = Math.toRadians(sunElevationDegrees);
        double azimuth = Math.toRadians(sunAzimuthDegrees);
        return new Vector3f(
                (float) (Math.sin(azimuth) * Math.cos(elevation)),
                (float) Math.sin(elevation),
                (float) (Math.cos(azimuth) * Math.cos(elevation)));
    }

    /** Copy with some values changed: {@code environment.with(d -> d.intensity = 2)}. */
    public Environment with(Consumer<Draft> change) {
        Draft draft = new Draft(this);
        change.accept(draft);
        return new Environment(draft.kind, draft.color, draft.intensity, draft.rotationDegrees,
                draft.sunElevationDegrees, draft.sunAzimuthDegrees, draft.haze, draft.hdri);
    }

    /** Editable copy used by {@link #with}. */
    public static final class Draft {
        public Kind kind;
        public Vector3f color;
        public float intensity;
        public float rotationDegrees;
        public float sunElevationDegrees;
        public float sunAzimuthDegrees;
        public float haze;
        public HdrImage hdri;

        private Draft(Environment e) {
            kind = e.kind;
            color = e.color;
            intensity = e.intensity;
            rotationDegrees = e.rotationDegrees;
            sunElevationDegrees = e.sunElevationDegrees;
            sunAzimuthDegrees = e.sunAzimuthDegrees;
            haze = e.haze;
            hdri = e.hdri;
        }
    }
}
