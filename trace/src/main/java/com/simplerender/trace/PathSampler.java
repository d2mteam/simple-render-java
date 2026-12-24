package com.simplerender.trace;

import com.simplerender.asset.MaterialData;
import com.simplerender.math.Vector3f;

/**
 * Follows paths of light backwards, from the camera into the scene. At every hit it looks for the lights, the
 * environment and glowing surfaces (next event estimation) and also goes on in a direction that the material
 * likes; both ways of finding a light are weighed against each other (multiple importance sampling). One per thread.
 */
final class PathSampler {
    /** How often light bounces, and how often when some of the bounces are through glass. */
    private static final int MAX_BOUNCES = 8;
    private static final int MAX_GLASS_BOUNCES = 24;
    private static final int MAX_PASSES = 64;
    /** Paths may end by chance after this many bounces. */
    private static final int SURE_BOUNCES = 3;
    /**
     * Indirect light that a single sample brings is cut off here (luminance; the screen shows white at about 1), or
     * a rare path to a bright place would leave a white dot that hundreds of samples do not wash out.
     */
    private static final float MAX_INDIRECT = 3.0f;

    /** What one path brought back, and what it saw first, for the denoiser. */
    static final class Result {
        Vector3f light;
        Vector3f albedo;
        Vector3f normal;
        /** Distance along the path to what was seen; negative for the environment. */
        float distance;
    }

    private final TraceScene scene;
    private final TraceEnvironment environment;
    private final Lamps lamps;
    private final Emitters emitters;
    private final Vector3f screenRight;
    private final float pixelAngle;
    private final float epsilon;

    private final Bvh.Hit hit = new Bvh.Hit();
    private final Bvh.Hit shadowHit = new Bvh.Hit();
    private final Bsdf bsdf = new Bsdf();
    private final float[] lampChance = new float[16];
    private final SampleSequence random;
    private final Result result = new Result();
    private boolean clamped; // indirect light is being added

    PathSampler(TraceScene scene, TraceEnvironment environment, Lamps lamps, Emitters emitters,
            Vector3f screenRight, float pixelAngle, SampleSequence random) {
        this.scene = scene;
        this.environment = environment;
        this.lamps = lamps;
        this.emitters = emitters;
        this.screenRight = screenRight;
        this.pixelAngle = pixelAngle;
        this.random = random;
        this.epsilon = 1e-6f + 4e-6f * scene.extent;
    }

    /**
     * The light that comes from {@code direction} to {@code origin}.
     *
     * @param near how far the ray starts, and {@code far} how far it sees, as the camera does
     * @return reused by the next call
     */
    Result trace(Vector3f origin, Vector3f direction, float near, float far) {
        Vector3f light = Vector3f.ZERO;
        Vector3f throughput = Vector3f.ONE;
        float min = near;
        float max = far;
        boolean seen = true;       // the path so far is what the camera sees: straight or bent through glass
        boolean scattered = false; // it has bounced off something rough
        int scatters = 0;
        int bounces = 0;
        int glassBounces = 0;
        int passes = 0;
        float pdf = Float.POSITIVE_INFINITY; // of the direction, seen from the last vertex that looked for light
        Vector3f vertex = origin;
        boolean guided = false;
        float travelled = 0.0f;
        result.albedo = Vector3f.ONE;
        result.normal = Vector3f.ZERO;
        result.distance = -1.0f;

        while (true) {
            if (!scene.bvh.closest(hit, origin.x(), origin.y(), origin.z(), direction.x(), direction.y(),
                    direction.z(), min, max)) {
                clamped = scatters >= 2;
                float weight = environment.hasDistribution() && Float.isFinite(pdf)
                        ? power(pdf, environment.pdf(direction)) : 1.0f;
                light = add(light, throughput, environment.radiance(direction, seen).scale(weight));
                break;
            }
            int triangle = hit.triangle;
            float u = hit.u;
            float v = hit.v;
            float distance = hit.distance;
            TraceScene.Item item = scene.item(triangle);
            MaterialData material = item.material();
            Vector3f toViewer = direction.scale(-1.0f);
            travelled += distance;
            SurfacePoint point = scene.point(triangle, u, v, toViewer, travelled * pixelAngle, screenRight);
            Surface surface = item.reader().read(point);

            Vector3f areaNormal = scene.areaNormal(triangle);
            Vector3f faceNormal = areaNormal.normalize();
            boolean inside = faceNormal.dot(direction) > 0.0f;
            Vector3f against = inside ? faceNormal.scale(-1.0f) : faceNormal; // the true normal, towards the ray
            float opacity = opacity(material, surface);
            boolean unseen = seen && inside && !material.doubleSided() && surface.transmission <= 0.0f
                    && material.alphaMode() != MaterialData.AlphaMode.BLEND;
            if (opacity <= 0.0f && material.alphaMode() == MaterialData.AlphaMode.MASK || unseen) {
                if (++passes > MAX_PASSES) {
                    break;
                }
                origin = point.position().subtract(against.scale(epsilon));
                min = 0.0f;
                max = Float.MAX_VALUE;
                continue;
            }

            bsdf.set(surface, point.faceNormal(), toViewer, opacity, inside, scattered);
            if (!guided && !bsdf.isSharp() && opacity > 0.5f) {
                guided = true;
                result.albedo = Colors.multiply(throughput, bsdf.albedo());
                result.normal = surface.normal;
                result.distance = travelled;
            }

            clamped = scatters >= 1;
            if (!Colors.isBlack(surface.emission)) {
                float weight = 1.0f;
                float density = emitters.density(triangle);
                if (density > 0.0f && Float.isFinite(pdf)) {
                    Vector3f to = point.position().subtract(vertex);
                    float cosine = Math.abs(faceNormal.dot(direction));
                    weight = power(pdf, density * to.dot(to) / Math.max(cosine, 1e-6f));
                }
                float coat = 1.0f - surface.clearcoat * coatFresnel(point.faceNormal().dot(toViewer));
                clamped = scatters >= 2;
                light = add(light, throughput, surface.emission.scale(coat * opacity * weight));
                clamped = scatters >= 1;
            }
            if (bounces >= MAX_BOUNCES || glassBounces >= MAX_GLASS_BOUNCES) {
                break;
            }

            Vector3f lifted = scene.smoothPosition(triangle, u, v, point.position(), point.side());
            Vector3f above = lifted.add(against.scale(epsilon));
            Vector3f below = point.position().subtract(against.scale(epsilon));
            if (bsdf.reflects()) {
                light = add(light, throughput, lampLight(point.position(), above, against, bounces == 0));
                light = add(light, throughput, environmentLight(above, against));
                light = add(light, throughput, emitterLight(point.position(), above, against));
            }

            Bsdf.Sample sample = bsdf.sample(random.next(), random.first(), random.second());
            if (sample == null) {
                break;
            }
            Vector3f next = sample.direction();
            boolean leaves = next.dot(faceNormal) > 0.0f;
            switch (sample.event()) {
                case PASS -> {
                    if (++passes > MAX_PASSES) {
                        return finish(light);
                    }
                    throughput = Colors.multiply(throughput, sample.weight());
                    origin = below;
                    min = 0.0f;
                    max = Float.MAX_VALUE;
                    continue;
                }
                case REFRACT -> {
                    if (next.dot(against) >= 0.0f) {
                        return finish(light); // bent by a normal that does not fit the triangle
                    }
                    // Out of the glass, an area lamp shows in it.
                    if (leaves) {
                        light = add(light, throughput, Colors.multiply(sample.weight(),
                                lampsSeen(point.position(), next)));
                    }
                    pdf = Float.POSITIVE_INFINITY;
                    origin = below;
                    glassBounces++;
                }
                default -> {
                    if (next.dot(against) <= 0.0f) {
                        return finish(light);
                    }
                    if (leaves && lamps.hasAreaLamps()) {
                        light = add(light, throughput, lampsHit(above, next, sample.pdf(), bsdfValue(sample)));
                    }
                    pdf = sample.pdf();
                    vertex = point.position();
                    origin = above;
                    seen = false;
                    bounces++;
                    if (sample.event() == Bsdf.Event.SCATTER) {
                        scattered = true;
                        scatters++;
                    }
                }
            }
            throughput = Colors.multiply(throughput, sample.weight());
            direction = next;
            min = 0.0f;
            max = Float.MAX_VALUE;
            if (bounces + glassBounces > SURE_BOUNCES) {
                float survive = Math.min(Colors.largest(throughput), 0.95f);
                if (!(random.next() < survive)) {
                    break;
                }
                throughput = throughput.scale(1.0f / survive);
            }
        }
        return finish(light);
    }

    private Result finish(Vector3f light) {
        result.light = Float.isFinite(light.x() + light.y() + light.z()) ? light : Vector3f.ZERO;
        return result;
    }

    private Vector3f add(Vector3f light, Vector3f throughput, Vector3f from) {
        if (from == Vector3f.ZERO) {
            return light;
        }
        Vector3f brought = Colors.multiply(throughput, from);
        if (clamped) {
            float brightness = Colors.luminance(brought);
            if (brightness > MAX_INDIRECT) {
                brought = brought.scale(MAX_INDIRECT / brightness);
            }
        }
        return light.add(brought);
    }

    /**
     * Light straight from the lamps. The first hit looks at all of them; later ones pick one, to save time.
     * {@link #lampChance} remembers how likely each was looked at.
     */
    private Vector3f lampLight(Vector3f position, Vector3f above, Vector3f against, boolean all) {
        int count = lamps.size();
        Vector3f light = Vector3f.ZERO;
        if (count == 0) {
            return light;
        }
        int only = -1;
        if (all) {
            for (int i = 0; i < count; i++) {
                lampChance[i] = 1.0f;
            }
        } else {
            float sum = 0.0f;
            for (int i = 0; i < count; i++) {
                lampChance[i] = lamps.importance(i, position);
                sum += lampChance[i];
            }
            float target = random.next() * sum;
            for (int i = 0; i < count; i++) {
                if (lampChance[i] > 0.0f && target >= 0.0f) {
                    only = i;
                }
                target -= lampChance[i];
                lampChance[i] /= Math.max(sum, 1e-30f);
            }
        }
        for (int i = 0; i < count; i++) {
            if (!all && i != only) {
                continue;
            }
            Lamps.Sample sample = lamps.sample(i, position, random.first(), random.second());
            if (sample == null) {
                continue;
            }
            Vector3f reflected = bsdf.evaluate(sample.direction(), true);
            if (Colors.isBlack(reflected)) {
                continue;
            }
            float weight = sample.pdf() > 0.0f
                    ? power(sample.pdf() * lampChance[i], bsdf.pdf(sample.direction())) : 1.0f;
            Vector3f visible = Vector3f.ONE;
            if (lamps.get(i).castsShadow()) {
                if (sample.shadow().dot(against) <= 0.0f) {
                    continue;
                }
                visible = transmittance(above, sample.shadow(), sample.distance());
            }
            light = light.add(Colors.multiply(Colors.multiply(reflected, sample.light()), visible)
                    .scale(weight / lampChance[i]));
        }
        return light;
    }

    /** What the material reflects in a sampled direction, the way it reflects lamps, divided by the pdf. */
    private Vector3f bsdfValue(Bsdf.Sample sample) {
        return bsdf.evaluate(sample.direction(), true).scale(1.0f / sample.pdf());
    }

    /** Light of the area lamps that the sampled direction runs into. */
    private Vector3f lampsHit(Vector3f from, Vector3f direction, float pdf, Vector3f weight) {
        Vector3f light = Vector3f.ZERO;
        for (int i = 0; i < lamps.size(); i++) {
            Lamps.Sample sample = lampChance[i] > 0.0f ? lamps.hit(i, from, direction) : null;
            if (sample == null) {
                continue;
            }
            Vector3f visible = lamps.get(i).castsShadow()
                    ? transmittance(from, sample.shadow(), sample.distance()) : Vector3f.ONE;
            float share = power(pdf, sample.pdf() * lampChance[i]) * sample.pdf();
            light = light.add(Colors.multiply(Colors.multiply(weight, sample.light()), visible).scale(share));
        }
        return light;
    }

    /** The radiance of the area lamps in a direction that only sampling the material finds. */
    private Vector3f lampsSeen(Vector3f from, Vector3f direction) {
        Vector3f light = Vector3f.ZERO;
        for (int i = 0; i < lamps.size(); i++) {
            Lamps.Sample sample = lamps.hit(i, from, direction);
            if (sample != null) {
                Vector3f visible = lamps.get(i).castsShadow()
                        ? transmittance(from, sample.shadow(), sample.distance()) : Vector3f.ONE;
                light = light.add(Colors.multiply(sample.light(), visible).scale(sample.pdf()));
            }
        }
        return light;
    }

    private Vector3f environmentLight(Vector3f above, Vector3f against) {
        if (!environment.hasDistribution()) {
            return Vector3f.ZERO;
        }
        Vector3f direction = environment.sample(random.first(), random.second());
        float pdf = environment.pdf(direction);
        if (!(pdf > 0.0f) || direction.dot(against) <= 0.0f) {
            return Vector3f.ZERO;
        }
        Vector3f reflected = bsdf.evaluate(direction, false);
        if (Colors.isBlack(reflected)) {
            return Vector3f.ZERO;
        }
        Vector3f visible = transmittance(above, direction, Float.MAX_VALUE);
        return Colors.multiply(Colors.multiply(reflected, environment.radiance(direction, false)), visible)
                .scale(power(pdf, bsdf.pdf(direction)) / pdf);
    }

    private Vector3f emitterLight(Vector3f position, Vector3f above, Vector3f against) {
        if (emitters.isEmpty()) {
            return Vector3f.ZERO;
        }
        int triangle = emitters.choose(random.next());
        float root = (float) Math.sqrt(random.first());
        float u = root * (1 - random.second());
        float v = root * random.second();
        Vector3f target = scene.corner(triangle, 0).scale(1 - u - v)
                .add(scene.corner(triangle, 1).scale(u))
                .add(scene.corner(triangle, 2).scale(v));
        Vector3f to = target.subtract(position);
        float squared = to.dot(to);
        float distance = (float) Math.sqrt(squared);
        if (!(distance > 4 * epsilon)) {
            return Vector3f.ZERO;
        }
        Vector3f direction = to.scale(1.0f / distance);
        float cosine = Math.abs(scene.areaNormal(triangle).normalize().dot(direction));
        if (cosine <= 1e-5f || direction.dot(against) <= 0.0f) {
            return Vector3f.ZERO;
        }
        Vector3f reflected = bsdf.evaluate(direction, false);
        if (Colors.isBlack(reflected)) {
            return Vector3f.ZERO;
        }
        TraceScene.Item item = scene.item(triangle);
        SurfacePoint point = scene.point(triangle, u, v, direction.scale(-1.0f), distance * pixelAngle, screenRight);
        Surface surface = item.reader().read(point);
        float opacity = opacity(item.material(), surface);
        float pdf = emitters.density(triangle) * squared / cosine;
        Vector3f visible = transmittance(above, direction, distance - 2 * epsilon);
        float coat = 1.0f - surface.clearcoat * coatFresnel(-point.faceNormal().dot(direction));
        return Colors.multiply(Colors.multiply(reflected, surface.emission), visible)
                .scale(coat * opacity * power(pdf, bsdf.pdf(direction)) / pdf);
    }

    private static float coatFresnel(float cosine) {
        float x = 1 - Math.clamp(cosine, 0.0f, 1.0f);
        return 0.04f + 0.96f * x * x * x * x * x;
    }

    private static float opacity(MaterialData material, Surface surface) {
        return switch (material.alphaMode()) {
            case OPAQUE -> 1.0f;
            case MASK -> surface.opacity < material.alphaCutoff() ? 0.0f : 1.0f;
            case BLEND -> Math.clamp(surface.opacity, 0.0f, 1.0f);
        };
    }

    /**
     * How much light of each colour gets along a ray. Through glass it goes straight, tinted and weakened by the
     * reflection, so that glass has light shadows without the noise of caustics.
     */
    private Vector3f transmittance(Vector3f from, Vector3f direction, float distance) {
        switch (scene.bvh.occlusion(shadowHit, from.x(), from.y(), from.z(), direction.x(), direction.y(),
                direction.z(), 0.0f, distance)) {
            case CLEAR -> {
                return Vector3f.ONE;
            }
            case BLOCKED -> {
                return Vector3f.ZERO;
            }
            default -> {
            }
        }
        Vector3f through = Vector3f.ONE;
        float min = 0.0f;
        for (int i = 0; i < MAX_PASSES; i++) {
            if (!scene.bvh.closest(shadowHit, from.x(), from.y(), from.z(), direction.x(), direction.y(),
                    direction.z(), min, distance)) {
                return through;
            }
            int triangle = shadowHit.triangle;
            float found = shadowHit.distance;
            TraceScene.Item item = scene.item(triangle);
            if (item.isSolid()) {
                return Vector3f.ZERO;
            }
            SurfacePoint point = scene.point(triangle, shadowHit.u, shadowHit.v, direction.scale(-1.0f),
                    found * pixelAngle, screenRight);
            Surface surface = item.reader().read(point);
            MaterialData material = item.material();
            float opacity = opacity(material, surface);
            float transmission = surface.transmission * (1.0f - surface.metallic);
            float bending = (surface.ior - 1.0f) / (surface.ior + 1.0f);
            float f0 = Math.min(2 * bending * bending * surface.specular, 1.0f);
            float x = 1 - Math.min(Math.abs(scene.areaNormal(triangle).normalize().dot(direction)), 1.0f);
            float fresnel = f0 + (Bsdf.grazing(surface) - f0) * x * x * x * x * x;
            Vector3f factor = new Vector3f(root(surface.baseColor.x()), root(surface.baseColor.y()),
                    root(surface.baseColor.z())).scale(opacity * transmission * (1 - fresnel));
            float open = 1.0f - opacity;
            if (material.alphaMode() == MaterialData.AlphaMode.MASK && opacity <= 0.0f) {
                factor = Vector3f.ONE;
            } else if (open > 0.0f) {
                factor = factor.add(new Vector3f(open, open, open));
            }
            through = Colors.multiply(through, factor);
            if (Colors.largest(through) < 1e-3f) {
                return Vector3f.ZERO;
            }
            min = found + epsilon;
        }
        return Vector3f.ZERO;
    }

    private static float root(float value) {
        return (float) Math.sqrt(Math.max(value, 0.0f));
    }

    /** Weight of a sample from the first way of finding a light against the second (power heuristic). */
    private static float power(float first, float second) {
        float a = first * first;
        float b = second * second;
        return a + b > 0.0f ? a / (a + b) : 0.0f;
    }
}
