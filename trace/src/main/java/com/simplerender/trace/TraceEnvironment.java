package com.simplerender.trace;

import com.simplerender.asset.HdrImage;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Environment;
import java.util.stream.IntStream;

/**
 * The environment of the scene: {@code sky.glsl} on the CPU. For a sky or an image it also chooses directions by
 * how bright they are, so that light from a small bright spot is found.
 */
final class TraceEnvironment {
    private static final float PI = (float) Math.PI;
    /** A larger image is averaged down to this width to choose directions from. */
    private static final int MAX_CELLS_ACROSS = 2048;
    /** Larger values of an image would be infinite on the GPU too. */
    private static final float MAX_VALUE = 65000.0f;

    private final Environment environment;
    private final HdrImage image;    // null unless an image is shown
    private final Vector3f sun;
    private final float cos;         // of the rotation
    private final float sin;
    private final int across;        // cells for choosing directions; 0 for a plain colour
    private final int down;
    private final Distribution rows;
    private final Distribution[] columns;

    TraceEnvironment(Environment environment) {
        this.environment = environment;
        image = environment.kind() == Environment.Kind.HDRI ? environment.hdri() : null;
        sun = environment.sunDirection();
        double rotation = Math.toRadians(environment.rotationDegrees());
        cos = (float) Math.cos(rotation);
        sin = (float) Math.sin(rotation);
        boolean sky = environment.kind() == Environment.Kind.SKY;
        across = image != null ? Math.min(image.width(), MAX_CELLS_ACROSS) : sky ? 256 : 0;
        down = image != null ? Math.max(across * image.height() / image.width(), 1) : sky ? 128 : 0;
        if (across == 0) {
            rows = null;
            columns = null;
            return;
        }
        float[][] weights = weights();
        columns = new Distribution[down];
        float[] rowWeights = new float[down];
        for (int y = 0; y < down; y++) {
            // Neighbours count too: what is read between two pixels spreads a bright one into them.
            float[] row = new float[across];
            float ring = (float) Math.sin((y + 0.5) / down * Math.PI);
            for (int x = 0; x < across; x++) {
                float around = 0.0f;
                for (int dy = -1; dy <= 1; dy++) {
                    float[] line = weights[Math.clamp(y + dy, 0, down - 1)];
                    around += line[Math.floorMod(x - 1, across)] + 2 * line[x] + line[(x + 1) % across];
                }
                row[x] = (around / 12 + weights[y][x]) * ring;
            }
            columns[y] = new Distribution(row);
            rowWeights[y] = columns[y].total();
        }
        rows = new Distribution(rowWeights);
    }

    /** Whether {@link #sample} can be used; without it, directions that a material chooses do just as well. */
    boolean hasDistribution() {
        return rows != null && rows.total() > 0.0f;
    }

    /** A direction, more often a bright one. */
    Vector3f sample(float first, float second) {
        int y = rows.choose(first);
        int x = columns[y].choose(second);
        float u = (x + columns[y].within(x, second)) / across;
        float v = (y + rows.within(y, first)) / down;
        float theta = v * PI;
        float phi = (u - 0.5f) * 2 * PI;
        float ring = (float) Math.sin(theta);
        float dx = ring * (float) Math.sin(phi);
        float dz = -ring * (float) Math.cos(phi);
        float height = (float) Math.cos(theta);
        if (image == null) {
            return new Vector3f(dx, height, dz);
        }
        // Back from the turned image to the world.
        return new Vector3f(cos * dx + sin * dz, height, -sin * dx + cos * dz);
    }

    /** How likely {@link #sample} is to give a direction, per steradian. */
    float pdf(Vector3f direction) {
        float[] uv = uv(direction);
        int x = Math.min((int) (uv[0] * across), across - 1);
        int y = Math.min((int) (uv[1] * down), down - 1);
        float ring = (float) Math.sin(uv[1] * PI);
        float cell = rows.probability(y) * columns[y].probability(x);
        return ring > 1e-6f ? cell * across * down / (2 * PI * PI * ring) : 0;
    }

    /** @param withSun false for lighting: the sun of a sky is a light of the scene and must not be counted twice */
    Vector3f radiance(Vector3f direction, boolean withSun) {
        Vector3f color;
        if (image != null) {
            float[] uv = uv(direction);
            color = read(uv[0], uv[1]);
        } else if (environment.kind() == Environment.Kind.SKY) {
            color = sky(direction, withSun);
        } else {
            color = environment.color();
        }
        return color.scale(environment.intensity());
    }

    /** Place in the image, from 0 to 1. */
    private float[] uv(Vector3f direction) {
        // Only an image is turned; the cells of a sky are those of the world.
        float x = image != null ? cos * direction.x() - sin * direction.z() : direction.x();
        float y = direction.y();
        float z = image != null ? sin * direction.x() + cos * direction.z() : direction.z();
        return new float[] { (float) (Math.atan2(x, -z) / (2 * Math.PI)) + 0.5f,
                (float) (Math.acos(Math.clamp(y, -1.0f, 1.0f)) / Math.PI) };
    }

    /** Between the four nearest pixels; the image repeats sideways. */
    private Vector3f read(float u, float v) {
        float x = u * image.width() - 0.5f;
        float y = v * image.height() - 0.5f;
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        float right = x - left;
        float bottom = y - top;
        float[] rgb = image.rgb();
        float red = 0;
        float green = 0;
        float blue = 0;
        for (int corner = 0; corner < 4; corner++) {
            int px = Math.floorMod(left + (corner & 1), image.width());
            int py = Math.clamp(top + (corner >> 1), 0, image.height() - 1);
            float weight = ((corner & 1) == 0 ? 1 - right : right) * ((corner >> 1) == 0 ? 1 - bottom : bottom);
            int at = (py * image.width() + px) * 3;
            red += weight * Math.min(rgb[at], MAX_VALUE);
            green += weight * Math.min(rgb[at + 1], MAX_VALUE);
            blue += weight * Math.min(rgb[at + 2], MAX_VALUE);
        }
        return new Vector3f(red, green, blue);
    }

    /** The brightness of each cell. */
    private float[][] weights() {
        float[][] weights = new float[down][across];
        IntStream.range(0, down).parallel().forEach(y -> {
            if (image == null) {
                for (int x = 0; x < across; x++) {
                    double theta = (y + 0.5) / down * Math.PI;
                    double phi = ((x + 0.5) / across - 0.5) * 2 * Math.PI;
                    Vector3f direction = new Vector3f((float) (Math.sin(theta) * Math.sin(phi)),
                            (float) Math.cos(theta), (float) (-Math.sin(theta) * Math.cos(phi)));
                    weights[y][x] = Colors.luminance(sky(direction, false));
                }
                return;
            }
            int top = y * image.height() / down;
            int bottom = Math.max((y + 1) * image.height() / down, top + 1);
            for (int x = 0; x < across; x++) {
                int left = x * image.width() / across;
                int right = Math.max((x + 1) * image.width() / across, left + 1);
                float sum = 0;
                for (int py = top; py < bottom; py++) {
                    for (int px = left; px < right; px++) {
                        int at = (py * image.width() + px) * 3;
                        float value = 0.2126f * image.rgb()[at] + 0.7152f * image.rgb()[at + 1]
                                + 0.0722f * image.rgb()[at + 2];
                        sum += value > 0 ? Math.min(value, MAX_VALUE) : 0;
                    }
                }
                weights[y][x] = sum / ((bottom - top) * (right - left));
            }
        });
        return weights;
    }

    // ---- The procedural sky, as in sky.glsl ------------------------------------------------

    private static final Vector3f RAYLEIGH = new Vector3f(0.046f, 0.108f, 0.265f);

    private static float airMass(float cosZenith) {
        float zenith = (float) Math.toDegrees(Math.acos(Math.clamp(cosZenith, 0.0f, 1.0f)));
        return 1.0f / (cosZenith + 0.50572f * (float) Math.pow(96.07995f - zenith, -1.6364f));
    }

    private float mieDepth() {
        return 0.01f + 0.25f * environment.haze();
    }

    private float daylight() {
        return smoothstep(-0.12f, 0.05f, sun.y());
    }

    private Vector3f sunTransmittance() {
        float mass = airMass(Math.max(sun.y(), 0.0f));
        float mie = mieDepth();
        return new Vector3f((float) Math.exp(-(RAYLEIGH.x() + mie) * mass),
                (float) Math.exp(-(RAYLEIGH.y() + mie) * mass), (float) Math.exp(-(RAYLEIGH.z() + mie) * mass));
    }

    private Vector3f skyAbove(Vector3f direction) {
        float mie = mieDepth();
        float cosSun = direction.dot(sun);
        float g = 0.76f;
        float phaseMie = (1 - g * g) / (float) Math.pow(1 + g * g - 2 * g * cosSun, 1.5);
        float phaseRayleigh = 0.75f * (1 + cosSun * cosSun);
        float path = Math.min(airMass(direction.y()), 6.0f);
        Vector3f inScattered = new Vector3f(channel(RAYLEIGH.x(), mie, phaseRayleigh, phaseMie, path),
                channel(RAYLEIGH.y(), mie, phaseRayleigh, phaseMie, path),
                channel(RAYLEIGH.z(), mie, phaseRayleigh, phaseMie, path));
        return Colors.multiply(sunTransmittance(), inScattered).scale(daylight())
                .add(new Vector3f(0.002f, 0.004f, 0.01f));
    }

    private static float channel(float rayleigh, float mie, float phaseRayleigh, float phaseMie, float path) {
        float depth = rayleigh + mie;
        return (rayleigh * phaseRayleigh + mie * phaseMie) / depth * (1 - (float) Math.exp(-depth * path));
    }

    private Vector3f sky(Vector3f direction, boolean withSun) {
        if (direction.y() >= 0.0f) {
            Vector3f color = skyAbove(direction);
            if (withSun) {
                float angle = (float) Math.acos(Math.clamp(direction.dot(sun), -1.0f, 1.0f));
                float disc = (1 - smoothstep(0.0085f, 0.0110f, angle)) * 30 * daylight();
                if (disc > 0) {
                    color = color.add(sunTransmittance().scale(disc));
                }
            }
            return color;
        }
        Vector3f horizon = skyAbove(new Vector3f(direction.x(), 0.02f, direction.z()).normalize());
        Vector3f lit = sunTransmittance().scale(2 * Math.max(sun.y(), 0.0f))
                .add(skyAbove(new Vector3f(0, 1, 0)).scale(1.5f)).scale(0.3f * daylight());
        Vector3f ground = lit.add(new Vector3f(0.001f, 0.002f, 0.004f));
        float far = (float) Math.exp(direction.y() * (30 - 22 * environment.haze()));
        return ground.scale(1 - far).add(horizon.scale(far));
    }

    private static float smoothstep(float from, float to, float value) {
        float t = Math.clamp((value - from) / (to - from), 0.0f, 1.0f);
        return t * t * (3 - 2 * t);
    }
}
