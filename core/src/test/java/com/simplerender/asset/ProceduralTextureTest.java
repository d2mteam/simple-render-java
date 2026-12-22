package com.simplerender.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.simplerender.asset.ProceduralTexture.Kind;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ProceduralTextureTest {
    /** A repeated image shows a seam if the pattern jumps at an edge; a fixed seed must give the same image. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    void tilesWithoutSeamsForAnyScaleAndIsDeterministic(Kind kind) {
        boolean cells = kind == Kind.NOISE || kind == Kind.VORONOI; // these are only defined inside 0..1
        for (int scale : new int[] { 1, 3, 7, 64 }) {
            ProceduralTexture settings = ProceduralTexture.defaults(kind).with(t -> t.scale = scale);
            ProceduralPattern pattern = ProceduralPattern.of(settings, 0.2f / scale);
            for (float t = 0.0f; t < 1.0f; t += 0.0137f) {
                float end = cells ? 1.0f - 1e-5f : 1.0f;
                assertEquals(pattern.mixAt(0.0f, t), pattern.mixAt(end, t), 0.02f, kind + " " + scale);
                assertEquals(pattern.mixAt(t, 0.0f), pattern.mixAt(t, end), 0.02f, kind + " " + scale);
            }
            assertArrayEquals(settings.generate(TextureColorSpace.SRGB).rgba(),
                    settings.generate(TextureColorSpace.SRGB).rgba());
        }
    }
}
