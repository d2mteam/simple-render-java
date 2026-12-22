package com.simplerender.scene;

/**
 * Switches and strengths for the screen-space effects.
 *
 * <p>A plain settings struct with public fields: create one, change what you need and pass
 * it to the engine. The engine keeps its own {@link #copy()}, so changing this object
 * afterwards has no effect until it is passed in again.
 */
public final class PostProcessSettings {
    /** Squeeze the brightness into what a screen can show; when off, everything above 1 is cut off. */
    public boolean toneMapping = true;
    public ToneMapper toneMapper = ToneMapper.ACES;
    /** Multiplies the brightness of the whole image; always applied. */
    public float exposure = 1.0f;

    /** Glow around things brighter than {@code bloomThreshold}. */
    public boolean bloom = true;
    /** How much of the glow is added, 1 = as much as there is light above the threshold. */
    public float bloomStrength = 0.35f;
    /** Brightness (after the exposure) from which things start to glow; 1 = the white of the screen. */
    public float bloomThreshold = 1.0f;
    /** How far the glow spreads, 0 to 1. */
    public float bloomRadius = 0.7f;

    public boolean colorGrading = true;
    /** 0 = grey, 1 = unchanged, 2 = twice as colourful. */
    public float saturation = 1.0f;

    public boolean depthOfField = false;
    /** Distance from the camera that is sharp, in world units. */
    public float dofFocus = 5.0f;
    /** Blur radius of things infinitely far away, in percent of the image height; closer to the focus, less. */
    public float dofScale = 3.0f;

    /** Blur caused by the camera moving or turning. */
    public boolean motionBlur = false;
    /** Part of the movement since the previous frame that is smeared, 0 to 1. */
    public float motionBlurStrength = 0.35f;

    /** Darker image corners. */
    public boolean vignette = true;
    /** How much darker the corners get, 0 to 1. */
    public float vignetteIntensity = 0.35f;

    public boolean filmGrain = false;
    /** Strength of the noise, as a part of the full brightness range of the screen. */
    public float filmGrainIntensity = 0.06f;

    /** Screen-space ambient occlusion: darker corners and gaps. */
    public boolean ssao = true;
    /** 0 = none, 1 = as computed, 2 = twice as dark. */
    public float ssaoStrength = 1.0f;
    /** How far surfaces can be apart and still shade each other, in world units. */
    public float ssaoRadius = 0.5f;

    /** Smooths jagged edges (FXAA). */
    public boolean antiAliasing = true;

    /** How HDR brightness is squeezed into the range of a screen. */
    public enum ToneMapper {
        /** Contrasty, film-like. */
        ACES,
        /** Softer; very bright colours fade to white. */
        AGX,
        /** Simple and flat. */
        REINHARD
    }

    public PostProcessSettings copy() {
        PostProcessSettings c = new PostProcessSettings();
        c.toneMapping = toneMapping;
        c.toneMapper = toneMapper;
        c.exposure = exposure;
        c.bloom = bloom;
        c.bloomStrength = bloomStrength;
        c.bloomThreshold = bloomThreshold;
        c.bloomRadius = bloomRadius;
        c.colorGrading = colorGrading;
        c.saturation = saturation;
        c.depthOfField = depthOfField;
        c.dofFocus = dofFocus;
        c.dofScale = dofScale;
        c.motionBlur = motionBlur;
        c.motionBlurStrength = motionBlurStrength;
        c.vignette = vignette;
        c.vignetteIntensity = vignetteIntensity;
        c.filmGrain = filmGrain;
        c.filmGrainIntensity = filmGrainIntensity;
        c.ssao = ssao;
        c.ssaoStrength = ssaoStrength;
        c.ssaoRadius = ssaoRadius;
        c.antiAliasing = antiAliasing;
        return c;
    }
}
