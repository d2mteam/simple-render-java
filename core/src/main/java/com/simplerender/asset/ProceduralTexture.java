package com.simplerender.asset;

import com.simplerender.math.Vector3f;
import java.util.function.Consumer;

/**
 * Settings of a generated texture. {@link #generate} computes the image, which tiles
 * seamlessly. Values outside of the ranges below are moved to the nearest allowed value.
 *
 * @param colorA     first colour (linear): dark parts of the noise, cells, bricks, squares, threads running down
 * @param colorB     second colour (linear): bright parts of the noise, cell borders, mortar, squares, threads
 *                   running across
 * @param scale      number of cells / bricks / squares / threads across the image, 1 to 64. An odd number of
 *                   squares cannot tile, so {@code CHECKER} rounds it up to an even one; {@code WEAVE} rounds
 *                   up to a multiple of {@code detail + 1}.
 * @param detail     {@code NOISE}: number of layers, each twice as fine as the one before, 1 to 8;
 *                   {@code WEAVE}: how many threads a thread runs over before it goes under one, 1 to 8:
 *                   1 = plain cloth, 2 or 3 = the slanted lines of denim, more = satin
 * @param gap        0 to 0.5; {@code BRICK}: width of the mortar, relative to the height of a brick;
 *                   {@code VORONOI}: width of the cell borders, relative to the size of a cell
 * @param randomness 0 to 1; {@code VORONOI}: how irregular the cells are; {@code BRICK}, {@code WEAVE}: how
 *                   much darker some bricks, or threads running down, are than others
 * @param seed       different seeds give different patterns
 * @param resolution width and height of the image in pixels, 16 to 2048
 */
public record ProceduralTexture(
        Kind kind,
        Vector3f colorA,
        Vector3f colorB,
        int scale,
        int detail,
        float gap,
        float randomness,
        int seed,
        int resolution) {

    public enum Kind {
        NOISE,
        VORONOI,
        BRICK,
        CHECKER,
        WEAVE
    }

    public ProceduralTexture {
        scale = Math.clamp(scale, 1, 64);
        detail = Math.clamp(detail, 1, 8);
        gap = Math.clamp(gap, 0.0f, 0.5f);
        randomness = Math.clamp(randomness, 0.0f, 1.0f);
        resolution = Math.clamp(resolution, 16, 2048);
    }

    /** Good starting settings for each kind. */
    public static ProceduralTexture defaults(Kind kind) {
        Vector3f dark = new Vector3f(0.05f, 0.05f, 0.05f);
        return switch (kind) {
            case NOISE -> new ProceduralTexture(kind, dark, Vector3f.ONE, 6, 5, 0.0f, 1.0f, 1, 512);
            case VORONOI -> new ProceduralTexture(kind, Vector3f.ONE, dark, 8, 1, 0.05f, 1.0f, 1, 512);
            case BRICK -> new ProceduralTexture(kind, new Vector3f(0.42f, 0.11f, 0.06f),
                    new Vector3f(0.55f, 0.52f, 0.47f), 8, 1, 0.12f, 0.35f, 1, 512);
            case CHECKER -> new ProceduralTexture(kind, new Vector3f(0.7f, 0.7f, 0.7f), dark, 8, 1, 0.0f, 0.0f, 1, 512);
            case WEAVE -> new ProceduralTexture(kind, new Vector3f(0.7f, 0.66f, 0.58f),
                    new Vector3f(0.55f, 0.51f, 0.44f), 32, 1, 0.0f, 0.3f, 1, 512);
        };
    }

    /** Computes the image, with colours encoded for {@code colorSpace}. */
    public TextureData generate(TextureColorSpace colorSpace) {
        return ProceduralTextureGenerator.generateColors(this, colorSpace);
    }

    /**
     * Computes a normal map of the same pattern: bright parts stand out and dark parts are deeper. Whatever
     * the colours are, {@code BRICK} has bricks that stand out from the mortar and {@code WEAVE} round threads.
     */
    public TextureData generateNormalMap() {
        return ProceduralTextureGenerator.generateNormals(this);
    }

    /** Copy with some values changed: {@code texture.with(d -> d.scale = 12)}. */
    public ProceduralTexture with(Consumer<Draft> change) {
        Draft draft = new Draft(this);
        change.accept(draft);
        return new ProceduralTexture(draft.kind, draft.colorA, draft.colorB, draft.scale, draft.detail, draft.gap,
                draft.randomness, draft.seed, draft.resolution);
    }

    /** Editable copy used by {@link #with}. */
    public static final class Draft {
        public Kind kind;
        public Vector3f colorA;
        public Vector3f colorB;
        public int scale;
        public int detail;
        public float gap;
        public float randomness;
        public int seed;
        public int resolution;

        private Draft(ProceduralTexture t) {
            kind = t.kind;
            colorA = t.colorA;
            colorB = t.colorB;
            scale = t.scale;
            detail = t.detail;
            gap = t.gap;
            randomness = t.randomness;
            seed = t.seed;
            resolution = t.resolution;
        }
    }
}
