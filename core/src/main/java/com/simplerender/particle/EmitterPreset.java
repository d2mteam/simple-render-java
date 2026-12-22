package com.simplerender.particle;

import com.simplerender.math.Rgba;
import com.simplerender.math.Vector3f;
import com.simplerender.particle.EmitterSettings.Blend;
import com.simplerender.particle.EmitterSettings.Look;
import com.simplerender.particle.EmitterSettings.Shape;

/** Ready-made emitters, at the size of real things (units are metres). */
public enum EmitterPreset {
    /** A campfire, about half a metre wide. Put the emitter on the ground. */
    FIRE,
    /** A plume as from a chimney, drifting away in the wind. */
    SMOKE,
    /** A shower of sparks as from a grinder, bouncing on a floor at height 0. Put it a little above that. */
    SPARKS,
    /** Snow falling on an area of 6 by 6 metres and staying there for a while. Put the emitter a few metres up. */
    SNOW;

    public EmitterSettings settings() {
        return switch (this) {
            case FIRE -> new EmitterSettings(Shape.DISC, new Vector3f(0.2f, 0.0f, 0.0f), 6.0f, 90.0f, 1000,
                    1.2f, 0.35f, 1.2f, 0.4f, -3.0f, Vector3f.ZERO, 0.8f, 2.5f, 0.4f, 0.1f, 0.35f,
                    new Rgba(1.0f, 0.6f, 0.15f, 0.3f), new Rgba(1.0f, 0.25f, 0.03f, 0.3f),
                    new Rgba(0.35f, 0.03f, 0.0f, 0.0f), 1.3f, Look.SMOKE, Blend.ADDITIVE, false, 0.0f, 0.3f);
            case SMOKE -> new EmitterSettings(Shape.DISC, new Vector3f(0.15f, 0.0f, 0.0f), 10.0f, 30.0f, 400,
                    6.0f, 0.3f, 1.2f, 0.3f, -0.4f, new Vector3f(0.6f, 0.0f, 0.1f), 0.5f, 0.6f, 0.3f, 2.0f, 0.3f,
                    new Rgba(0.3f, 0.3f, 0.3f, 0.55f), new Rgba(0.4f, 0.4f, 0.42f, 0.35f),
                    new Rgba(0.5f, 0.5f, 0.52f, 0.0f), 1.0f, Look.SMOKE, Blend.NORMAL, false, 0.0f, 0.3f);
            case SPARKS -> new EmitterSettings(Shape.SPHERE, new Vector3f(0.02f, 0.0f, 0.0f), 35.0f, 300.0f, 1500,
                    1.2f, 0.4f, 5.0f, 0.4f, 9.81f, Vector3f.ZERO, 0.4f, 0.0f, 0.025f, 0.01f, 0.3f,
                    new Rgba(1.0f, 0.9f, 0.6f, 1.0f), new Rgba(1.0f, 0.5f, 0.15f, 1.0f),
                    new Rgba(0.8f, 0.15f, 0.02f, 0.0f), 8.0f, Look.STREAK, Blend.ADDITIVE, true, 0.0f, 0.35f);
            case SNOW -> new EmitterSettings(Shape.BOX, new Vector3f(3.0f, 0.1f, 3.0f), 180.0f, 300.0f, 3200,
                    9.0f, 0.2f, 0.15f, 1.0f, 1.0f, new Vector3f(0.25f, 0.0f, 0.1f), 1.2f, 0.5f, 0.05f, 0.04f, 0.4f,
                    new Rgba(0.9f, 0.93f, 1.0f, 0.9f), new Rgba(0.9f, 0.93f, 1.0f, 0.9f),
                    new Rgba(0.9f, 0.93f, 1.0f, 0.0f), 1.0f, Look.FLAKE, Blend.NORMAL, true, 0.0f, 0.0f);
        };
    }
}
