package com.simplerender.asset;

/**
 * The shapes of a {@link ProceduralTexture}, without its colours: tells for every point how much
 * of the second colour is there.
 *
 * <p>The image covers the square from (0, 0), its top left corner, to (1, 1). Every pattern
 * repeats outside of it, so the image tiles. Edges are blurred over a distance called
 * {@code softness}: one pixel gives clean edges, more gives slopes to make normal maps from.
 */
interface ProceduralPattern {
    /** 0 = only the first colour, 1 = only the second one. */
    float mixAt(float u, float v);

    /** Brightness of the first colour, 0 to 1. */
    default float shadeAt(float u, float v) {
        return 1.0f;
    }

    /**
     * How far the surface stands out, 0 to 1. Patterns without a shape of their own stand out where they are
     * bright: {@code brightnessA} and {@code brightnessB} are those of the two colours.
     */
    default float heightAt(float u, float v, float brightnessA, float brightnessB) {
        return lerp(brightnessA, brightnessB, mixAt(u, v));
    }

    static ProceduralPattern of(ProceduralTexture settings, float softness) {
        return switch (settings.kind()) {
            case NOISE -> new Noise(settings);
            case VORONOI -> new Voronoi(settings, softness);
            case BRICK -> new Brick(settings, softness);
            case CHECKER -> new Checker(settings, softness);
            case WEAVE -> new Weave(settings, softness);
        };
    }

    /** Gradient (Perlin) noise in several layers, each twice as fine and half as strong as the one before. */
    final class Noise implements ProceduralPattern {
        /** How far the noise swings around the middle; this uses the full range and rarely cuts off a peak. */
        private static final float CONTRAST = 0.95f;
        private static final int DIRECTIONS = 64;
        private static final float[] DIRECTION_X = new float[DIRECTIONS];
        private static final float[] DIRECTION_Y = new float[DIRECTIONS];

        static {
            for (int i = 0; i < DIRECTIONS; i++) {
                DIRECTION_X[i] = (float) Math.cos(2 * Math.PI * i / DIRECTIONS);
                DIRECTION_Y[i] = (float) Math.sin(2 * Math.PI * i / DIRECTIONS);
            }
        }

        private final int scale;
        private final int seed;
        private final float[] layerStrength;

        Noise(ProceduralTexture settings) {
            scale = settings.scale();
            seed = settings.seed();
            layerStrength = new float[settings.detail()];
            float sumOfSquares = 0.0f;
            for (int layer = 0; layer < layerStrength.length; layer++) {
                layerStrength[layer] = visibility(settings.resolution(), scale << layer) / (1 << layer);
                sumOfSquares += layerStrength[layer] * layerStrength[layer];
            }
            for (int layer = 0; sumOfSquares > 0.0f && layer < layerStrength.length; layer++) {
                layerStrength[layer] *= CONTRAST / (float) Math.sqrt(sumOfSquares);
            }
        }

        @Override
        public float mixAt(float u, float v) {
            float value = 0.5f;
            for (int layer = 0; layer < layerStrength.length && layerStrength[layer] > 0.0f; layer++) {
                int cells = scale << layer;
                value += layerStrength[layer] * gradientNoise(u * cells, v * cells, cells, seed * 31 + layer);
            }
            return Math.clamp(value, 0.0f, 1.0f);
        }

        /** Every whole-numbered point has a random direction in which the noise rises; in between it is blended. */
        private static float gradientNoise(float x, float y, int period, int seed) {
            int left = (int) x;
            int top = (int) y;
            int right = left + 1 == period ? 0 : left + 1;
            int bottom = top + 1 == period ? 0 : top + 1;
            float dx = x - left;
            float dy = y - top;
            float blendX = smooth(dx);
            float upper = lerp(slope(left, top, seed, dx, dy), slope(right, top, seed, dx - 1, dy), blendX);
            float lower = lerp(slope(left, bottom, seed, dx, dy - 1), slope(right, bottom, seed, dx - 1, dy - 1),
                    blendX);
            return lerp(upper, lower, smooth(dy));
        }

        private static float slope(int x, int y, int seed, float dx, float dy) {
            int direction = hash(x, y, seed) & DIRECTIONS - 1;
            return DIRECTION_X[direction] * dx + DIRECTION_Y[direction] * dy;
        }

        private static float smooth(float t) {
            return t * t * t * (t * (t * 6 - 15) + 10);
        }
    }

    /** One random point per grid cell; the borders run halfway between neighbouring points. */
    final class Voronoi implements ProceduralPattern {
        /** Points this many grid cells away can matter; the grid is stored with a margin of repeated cells. */
        private static final int REACH = 2;

        private final int scale;
        private final int stride;
        private final float[] pointX;
        private final float[] pointY;
        private final float gap;
        private final float softness;

        Voronoi(ProceduralTexture settings, float softness) {
            scale = settings.scale();
            gap = settings.gap();
            this.softness = softness * scale;
            stride = scale + 2 * REACH;
            pointX = new float[stride * stride];
            pointY = new float[stride * stride];
            for (int i = 0; i < stride * stride; i++) {
                int cellX = i % stride - REACH;
                int cellY = i / stride - REACH;
                int wrappedX = Math.floorMod(cellX, scale);
                int wrappedY = Math.floorMod(cellY, scale);
                float jitterX = random(wrappedX, wrappedY, settings.seed()) - 0.5f;
                float jitterY = random(wrappedX, wrappedY, ~settings.seed()) - 0.5f;
                pointX[i] = cellX + 0.5f + jitterX * settings.randomness();
                pointY[i] = cellY + 0.5f + jitterY * settings.randomness();
            }
        }

        @Override
        public float mixAt(float u, float v) {
            float x = u * scale;
            float y = v * scale;
            int firstRow = (int) y * stride + (int) x;

            float nearest = Float.MAX_VALUE;
            float nearestX = 0.0f;
            float nearestY = 0.0f;
            for (int row = firstRow; row <= firstRow + 2 * REACH * stride; row += stride) {
                for (int i = row; i <= row + 2 * REACH; i++) {
                    float dx = pointX[i] - x;
                    float dy = pointY[i] - y;
                    float distance = dx * dx + dy * dy;
                    if (distance < nearest) {
                        nearest = distance;
                        nearestX = dx;
                        nearestY = dy;
                    }
                }
            }

            float border = Float.MAX_VALUE; // distance to the closest border
            for (int row = firstRow; row <= firstRow + 2 * REACH * stride; row += stride) {
                for (int i = row; i <= row + 2 * REACH; i++) {
                    float dx = pointX[i] - x;
                    float dy = pointY[i] - y;
                    float apart = (dx - nearestX) * (dx - nearestX) + (dy - nearestY) * (dy - nearestY);
                    if (apart > 1e-8f) {
                        float toBorder = (dx * dx + dy * dy - nearest) / (2 * (float) Math.sqrt(apart));
                        border = Math.min(border, toBorder);
                    }
                }
            }
            float covered = Math.min(border + softness / 2, gap / 2) - Math.max(border - softness / 2, -gap / 2);
            return Math.clamp(covered / softness, 0.0f, 1.0f);
        }
    }

    /**
     * Rows of bricks that are twice as long as high, every other row shifted by half a brick. The
     * number of rows is always even, so the shifted rows also match when the image is tiled.
     */
    final class Brick implements ProceduralPattern {
        /** Darkest brick with full randomness. */
        private static final float MIN_SHADE = 0.2f;

        private final int columns;
        private final int rows;
        private final float gap; // in brick heights
        private final float softness;
        private final int seed;
        private final float darkening;

        Brick(ProceduralTexture settings, float softness) {
            columns = settings.scale();
            rows = 2 * columns;
            gap = settings.gap();
            this.softness = softness;
            seed = settings.seed();
            darkening = settings.randomness() * (1 - MIN_SHADE);
        }

        @Override
        public float mixAt(float u, float v) {
            float top = (v - softness / 2) * rows;
            float bottom = (v + softness / 2) * rows;
            float brick = 0.0f;
            for (int row = floor(top); row <= floor(bottom); row++) {
                float height = Math.min(bottom, row + 1 - gap / 2) - Math.max(top, row + gap / 2);
                if (height > 0.0f) {
                    float left = (u - softness / 2) * columns + shift(row);
                    float right = (u + softness / 2) * columns + shift(row);
                    brick += height * (brickLength(right) - brickLength(left)) / (right - left);
                }
            }
            return 1.0f - brick / (bottom - top);
        }

        /** The bricks stand out from the mortar, whatever the colours are. */
        @Override
        public float heightAt(float u, float v, float brightnessA, float brightnessB) {
            return 1.0f - mixAt(u, v);
        }

        /** How much of the way from 0 to {@code x} along a row is brick; the rest is mortar. */
        private float brickLength(float x) {
            float mortar = gap / 2; // a brick is two heights long
            int whole = floor(x);
            return whole * (1 - mortar) + Math.clamp(x - whole - mortar / 2, 0.0f, 1 - mortar);
        }

        @Override
        public float shadeAt(float u, float v) {
            int row = floor(v * rows);
            int column = floor(u * columns + shift(row)) % columns;
            return 1.0f - darkening * random(column, row, seed);
        }

        private static float shift(int row) {
            return (row & 1) * 0.5f;
        }
    }

    /** Squares. An odd number of them would not match when tiled, so it is rounded up to an even one. */
    final class Checker implements ProceduralPattern {
        private final int squares;
        private final float softness;

        Checker(ProceduralTexture settings, float softness) {
            squares = (settings.scale() + 1) / 2 * 2;
            this.softness = softness * squares;
        }

        @Override
        public float mixAt(float u, float v) {
            return 0.5f - 0.5f * stripes(u * squares) * stripes(v * squares);
        }

        /** 1 on even stripes, -1 on odd ones, averaged over the distance {@code softness}. */
        private float stripes(float x) {
            return (zigzag(x + softness / 2) - zigzag(x - softness / 2)) / softness;
        }

        /** Rises from 0 to 1 on even stripes and falls back to 0 on odd ones. */
        private static float zigzag(float x) {
            return 1.0f - Math.abs(x - 2 * floor(x / 2) - 1);
        }
    }

    /**
     * Cloth: threads of the first colour run down and threads of the second colour run across. Where they
     * cross, one of them is on top. A thread that runs down goes over {@code over} threads and then under one,
     * each one a step later than its neighbour. The number of threads is rounded up so that this tiles.
     */
    final class Weave implements ProceduralPattern {
        /** Darkest thread with full randomness. */
        private static final float MIN_SHADE = 0.3f;

        private final int over;
        private final int threads;
        private final float softness;
        private final int seed;
        private final float darkening;

        Weave(ProceduralTexture settings, float softness) {
            over = settings.detail();
            threads = (settings.scale() + over) / (over + 1) * (over + 1);
            this.softness = Math.min(softness * threads, 1.0f);
            seed = settings.seed();
            darkening = settings.randomness() * (1 - MIN_SHADE);
        }

        @Override
        public float mixAt(float u, float v) {
            float left = u * threads - softness / 2;
            float top = v * threads - softness / 2;
            int column = floor(left);
            int row = floor(top);
            float nextColumn = Math.clamp((left - column - 1) / softness + 1, 0.0f, 1.0f);
            float nextRow = Math.clamp((top - row - 1) / softness + 1, 0.0f, 1.0f);
            return lerp(lerp(across(column, row), across(column + 1, row), nextColumn),
                    lerp(across(column, row + 1), across(column + 1, row + 1), nextColumn), nextRow);
        }

        /** 1 if the thread that runs across is on top where these two cross, else 0. */
        private float across(int column, int row) {
            return Math.floorMod(column + row, over + 1) < over ? 0.0f : 1.0f;
        }

        @Override
        public float shadeAt(float u, float v) {
            return 1.0f - darkening * random((int) (u * threads), 0, seed);
        }

        /** Threads are round, and bend down at both ends of the part that is on top. */
        @Override
        public float heightAt(float u, float v, float brightnessA, float brightnessB) {
            int column = (int) (u * threads);
            int row = (int) (v * threads);
            float x = u * threads - column;
            float y = v * threads - row;
            int step = Math.floorMod(column + row, over + 1);
            boolean down = step < over;
            float side = 2 * (down ? x : y) - 1;
            float end = 2 * (down ? (step + y) / over : x) - 1;
            return (1 - side * side) * (float) Math.sqrt(1 - end * end);
        }
    }

    /** Fades out shapes smaller than two pixels, which would only be flickering dots in the image. */
    private static float visibility(int resolution, int cells) {
        return Math.clamp((float) resolution / cells - 1.0f, 0.0f, 1.0f);
    }

    /** Pseudo-random number from 0 to 1 that depends only on the arguments. */
    private static float random(int x, int y, int seed) {
        return (hash(x, y, seed) >>> 8) * 0x1p-24f;
    }

    private static int hash(int x, int y, int seed) {
        int h = x * 0x9E3779B1 + y * 0x85EBCA77 + seed * 0xC2B2AE3D;
        h = (h ^ h >>> 15) * 0x2C1B3C6D;
        h = (h ^ h >>> 12) * 0x297A2D39;
        return h ^ h >>> 15;
    }

    private static int floor(float x) {
        int truncated = (int) x;
        return truncated > x ? truncated - 1 : truncated;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
