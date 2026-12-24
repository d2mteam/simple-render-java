package com.simplerender.trace;

import com.simplerender.math.Vector3f;

/**
 * Disney's principled BRDF as {@code principled.glsl} has it, with glass (Walter et al., 2007) and see-through
 * surfaces on top: how much light a point sends to the viewer, and directions that are likely to bring much of it.
 *
 * <p>The scene's lights are reflected exactly as {@code lighting.glsl} does it. All other light follows
 * {@code environment.glsl}, where the diffuse part gets only what the highlight leaves over, so that a surface
 * never sends out more than it receives.
 *
 * <p>Set it to a point with {@link #set}, then use it; one per thread.
 */
final class Bsdf {
    private static final float PI = (float) Math.PI;
    private static final float MIN_ROUGHNESS = 0.045f;
    private static final float MIN_SHEEN_ROUGHNESS = 0.1f;
    private static final float COAT_F0 = 0.04f;
    /** Surfaces smoother than this count as mirrors: what they show is not blurred by a bounce. */
    static final float SHARP = 0.15f;
    /**
     * A path that has been scattered sees every surface at least this rough. A lamp found by way of a mirror and then
     * a matt surface (a caustic) is found so rarely that it would stay a white dot in the picture.
     */
    private static final float SCATTERED_ROUGHNESS = 0.2f;

    /** What kind of way a sampled direction took. */
    enum Event {
        /** Scattered back, in all directions or blurred. */
        SCATTER,
        /** Mirrored by a smooth surface. */
        MIRROR,
        /** Bent into or out of glass. */
        REFRACT,
        /** Straight through, as if the surface were not there. */
        PASS
    }

    /**
     * @param weight what to multiply the light from there with
     * @param pdf    how likely the direction was, per steradian; infinite for {@code REFRACT} and {@code PASS}, which
     *               no other method of sampling can find
     */
    record Sample(Vector3f direction, Vector3f weight, float pdf, Event event) {
    }

    private Vector3f tangent;
    private Vector3f bitangent;
    private Vector3f normal;
    private Vector3f toViewer;
    private Vector3f view; // in the frame of tangent, bitangent and normal
    private float roughness;
    private float ax;
    private float ay;
    private Vector3f f0;
    private float f90;
    private Vector3f diffuseColor;
    private float subsurface;
    private Vector3f sheen;
    private float sheenRoughness;
    private float clearcoat;
    private float coatRoughness;
    private Vector3f coatNormal;
    private float coatNoV;
    private float belowCoat;
    private float belowSheen;
    private Vector3f reflectance; // of the highlight, under light from all around
    private float opacity;
    private float transmission;
    private Vector3f tint;        // of one surface of glass
    private float ior;
    private boolean leaving;      // the ray comes from inside the glass
    private Vector3f passing;     // what goes straight through

    private float diffuseShare;
    private float specularShare;
    private float coatShare;
    private float refractShare;
    private float passShare;

    /**
     * @param surface  the material at the point
     * @param smooth   the normal without the normal map, for the clearcoat
     * @param viewer   unit vector to where the ray came from
     * @param opaque   how much of the surface is there: less than 1 for a {@code BLEND} material
     * @param inside   the ray comes from behind the front of the surface
     * @param scattered the path has bounced off something rough before: glass is crossed straight, without bending,
     *                  and mirrors are blurred
     */
    void set(Surface surface, Vector3f smooth, Vector3f viewer, float opaque, boolean inside, boolean scattered) {
        toViewer = viewer;
        normal = facing(surface.normal);
        Vector3f along = surface.tangent.subtract(normal.scale(normal.dot(surface.tangent)));
        if (!(along.dot(along) > 1e-12f)) {
            along = normal.cross(Math.abs(normal.y()) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0));
        }
        tangent = along.normalize();
        bitangent = normal.cross(tangent);
        view = toLocal(viewer);
        view = new Vector3f(view.x(), view.y(), Math.max(view.z(), 1e-3f));

        float metallic = surface.metallic;
        float smoothest = scattered ? SCATTERED_ROUGHNESS : MIN_ROUGHNESS;
        roughness = Math.max(surface.roughness, smoothest);
        float aspect = (float) Math.sqrt(1.0f - 0.9f * surface.anisotropic);
        ax = Math.min(roughness * roughness / aspect, 1.0f);
        ay = Math.min(roughness * roughness * aspect, 1.0f);

        Vector3f base = surface.baseColor;
        float brightness = 0.3f * base.x() + 0.6f * base.y() + 0.1f * base.z();
        Vector3f hue = brightness > 0.0f ? base.scale(1.0f / brightness) : Vector3f.ONE;
        ior = Math.max(surface.ior, 1.0f);
        float bending = (ior - 1.0f) / (ior + 1.0f);
        float strength = 2 * bending * bending * surface.specular;
        Vector3f nonMetal = mix(Vector3f.ONE, hue, surface.specularTint).scale(strength);
        nonMetal = new Vector3f(Math.min(nonMetal.x(), 1), Math.min(nonMetal.y(), 1), Math.min(nonMetal.z(), 1));
        f0 = mix(nonMetal, base, metallic);
        f90 = grazing(surface) * (1 - metallic) + metallic;
        diffuseColor = base.scale(1.0f - metallic);
        subsurface = surface.subsurface;

        sheen = surface.sheen;
        sheenRoughness = Math.max(surface.sheenRoughness, MIN_SHEEN_ROUGHNESS);
        belowSheen = 1.0f - Colors.largest(sheen) * sheenAlbedo(view.z(), sheenRoughness);
        clearcoat = surface.clearcoat;
        coatRoughness = Math.max(surface.clearcoatRoughness, smoothest);
        coatNormal = facing(smooth);
        coatNoV = Math.max(coatNormal.dot(viewer), 1e-3f);
        belowCoat = 1.0f - clearcoat * schlick(COAT_F0, coatNoV);
        reflectance = environmentBrdf(view.z());

        opacity = opaque;
        transmission = surface.transmission * (1.0f - metallic);
        tint = new Vector3f((float) Math.sqrt(Math.max(base.x(), 0)), (float) Math.sqrt(Math.max(base.y(), 0)),
                (float) Math.sqrt(Math.max(base.z(), 0)));
        leaving = inside && transmission > 0.0f && !scattered;
        shares(scattered);
    }

    /** What a non-metal reflects at grazing angles: nearly all, but less if light hardly bends in it. */
    static float grazing(Surface surface) {
        float bending = (surface.ior - 1.0f) / (surface.ior + 1.0f);
        return Math.min(4 * surface.specular, 1.0f) * Math.min(50 * bending * bending, 1.0f);
    }

    private Vector3f facing(Vector3f n) {
        float cosine = n.dot(toViewer);
        return cosine < 0.01f ? n.add(toViewer.scale(0.01f - cosine)).normalize() : n;
    }

    /** How often each part is chosen: about as often as it gives light. */
    private void shares(boolean straight) {
        float below = belowCoat * belowSheen;
        Vector3f diffuse = Colors.multiply(diffuseColor, Vector3f.ONE.subtract(reflectance))
                .scale(below * opacity * (1.0f - transmission))
                .add(sheen.scale(belowCoat * opacity * sheenAlbedo(view.z(), sheenRoughness)));
        float diffuseWeight = Math.max(Colors.luminance(diffuse), 0.0f);
        float fresnel = Colors.luminance(fresnelAt(view.z()));
        float specularWeight = below * (transmission > 0.0f ? Math.max(fresnel, 0.05f)
                : Colors.luminance(reflectance));
        float coatWeight = clearcoat * schlick(COAT_F0, coatNoV);
        // Highlights of bright lights matter even where little is mirrored.
        if (specularWeight > 0.0f) {
            specularWeight = Math.max(specularWeight, 0.12f * diffuseWeight);
        }
        if (coatWeight > 0.0f) {
            coatWeight = Math.max(coatWeight, 0.08f * diffuseWeight);
        }
        float through = Math.max(1.0f - fresnel, 0.0f) * belowCoat;
        passing = Vector3f.ONE.scale(1.0f - opacity);
        float refractWeight = 0.0f;
        if (straight) {
            passing = passing.add(tint.scale(opacity * transmission));
        } else if (transmission > 0.0f) {
            refractWeight = Math.max(1.0f - fresnel, 0.1f) * belowCoat * opacity * transmission
                    * Math.max(Colors.luminance(tint), 0.02f);
        }
        passing = passing.scale(through);
        float passWeight = Colors.largest(passing) > 0.0f ? Math.max(Colors.luminance(passing), 0.02f) : 0.0f;
        float sum = diffuseWeight + specularWeight + coatWeight + refractWeight + passWeight;
        float scale = sum > 0.0f ? 1.0f / sum : 0.0f;
        diffuseShare = diffuseWeight * scale;
        specularShare = specularWeight * scale;
        coatShare = coatWeight * scale;
        refractShare = refractWeight * scale;
        passShare = passWeight * scale;
    }

    /** Whether light from a lamp or the environment can be reflected at all. */
    boolean reflects() {
        return diffuseShare + specularShare + coatShare > 0.0f;
    }

    /**
     * How much of the light from a direction is reflected to the viewer, the cosine of its angle included.
     *
     * @param lamp the light comes straight from a light of the scene
     */
    Vector3f evaluate(Vector3f toLight, boolean lamp) {
        Vector3f l = toLocal(toLight);
        float cosine = l.z();
        Vector3f result = Vector3f.ZERO;
        if (cosine > 0.0f) {
            Vector3f diffuse = lamp ? diffuseBrdf(l) : scattered(l);
            result = diffuse.scale(cosine * opacity * (1.0f - transmission));
            float loh = Math.clamp(l.dot(view.add(l).normalize()), 0.0f, 1.0f);
            result = result.add(fresnelAt(loh).scale(cosine * belowCoat * belowSheen * ggx(l)));
        }
        if (clearcoat > 0.0f) {
            float coatCosine = coatNormal.dot(toLight);
            if (coatCosine > 0.0f) {
                float coat = coatCosine * coatBrdf(toLight);
                result = result.add(new Vector3f(coat, coat, coat));
            }
        }
        return result;
    }

    /** How likely {@link #sample} is to give a reflected direction, per steradian. */
    float pdf(Vector3f direction) {
        Vector3f l = toLocal(direction);
        float result = 0.0f;
        if (l.z() > 0.0f) {
            result += diffuseShare * l.z() / PI;
            Vector3f h = view.add(l).normalize();
            result += specularShare * distribution(h) / (4 * view.z() * (1 + lambda(view)));
        }
        if (coatShare > 0.0f && coatNormal.dot(direction) > 0.0f) {
            Vector3f h = toViewer.add(direction).normalize();
            float alpha = coatRoughness * coatRoughness;
            float noh = Math.max(coatNormal.dot(h), 0.0f);
            float k = (1 - noh * noh) / (alpha * alpha) + noh * noh;
            float d = 1.0f / (PI * alpha * alpha * k * k);
            float alongNormal = coatNoV * coatNoV;
            float g1 = 2.0f / (1 + (float) Math.sqrt(1 + alpha * alpha * (1 - alongNormal) / alongNormal));
            result += coatShare * g1 * d / (4 * coatNoV);
        }
        return result;
    }

    /**
     * A direction the light can come from, or {@code null} if this path ends here.
     *
     * @param choice chooses the part of the material
     */
    Sample sample(float choice, float first, float second) {
        if (choice < passShare) {
            return new Sample(toViewer.scale(-1.0f), passing.scale(1.0f / passShare), Float.POSITIVE_INFINITY,
                    Event.PASS);
        }
        choice -= passShare;
        if (choice < refractShare) {
            return refract(first, second);
        }
        choice -= refractShare;
        Vector3f direction;
        Event event = Event.SCATTER;
        if (choice < diffuseShare) {
            float r = (float) Math.sqrt(first);
            float angle = 2 * PI * second;
            direction = toWorld(new Vector3f(r * (float) Math.cos(angle), r * (float) Math.sin(angle),
                    (float) Math.sqrt(1 - first)));
        } else if (choice - diffuseShare < specularShare) {
            Vector3f h = visibleNormal(view, ax, ay, first, second);
            direction = toWorld(h.scale(2 * view.dot(h)).subtract(view));
            event = roughness < SHARP ? Event.MIRROR : Event.SCATTER;
        } else if (coatShare > 0.0f) {
            Vector3f x = coatNormal.cross(Math.abs(coatNormal.y()) < 0.9f ? new Vector3f(0, 1, 0)
                    : new Vector3f(1, 0, 0)).normalize();
            Vector3f y = coatNormal.cross(x);
            float alpha = coatRoughness * coatRoughness;
            Vector3f v = new Vector3f(toViewer.dot(x), toViewer.dot(y), coatNoV);
            Vector3f h = visibleNormal(v, alpha, alpha, first, second);
            Vector3f l = h.scale(2 * v.dot(h)).subtract(v);
            direction = x.scale(l.x()).add(y.scale(l.y())).add(coatNormal.scale(l.z()));
            event = coatRoughness < SHARP ? Event.MIRROR : Event.SCATTER;
        } else {
            return null;
        }
        float pdf = pdf(direction);
        if (!(pdf > 0.0f)) {
            return null;
        }
        return new Sample(direction, evaluate(direction, false).scale(1.0f / pdf), pdf, event);
    }

    private Sample refract(float first, float second) {
        Vector3f h = visibleNormal(view, ax, ay, first, second);
        float cosine = view.dot(h);
        float eta = leaving ? ior : 1.0f / ior;
        float k = 1 - eta * eta * (1 - cosine * cosine);
        if (k < 0.0f) {
            return null; // all of it is mirrored here
        }
        Vector3f l = view.scale(-eta).add(h.scale(eta * cosine - (float) Math.sqrt(k)));
        if (l.z() >= 0.0f) {
            return null;
        }
        // Of the facets that the viewer sees, the share that the light sees too.
        float shadowing = (1 + lambda(view)) / (1 + lambda(view) + lambda(l));
        float through = shadowing * belowCoat * opacity * transmission / refractShare;
        Vector3f weight = Colors.multiply(tint, Vector3f.ONE.subtract(fresnelAt(cosine))).scale(through);
        Event event = ior > 1.0f ? Event.REFRACT : Event.PASS;
        return new Sample(toWorld(l), weight, Float.POSITIVE_INFINITY, event);
    }

    /** A facet normal, as often as the viewer sees facets that face that way (Heitz, 2018). */
    private static Vector3f visibleNormal(Vector3f v, float ax, float ay, float first, float second) {
        Vector3f stretched = new Vector3f(ax * v.x(), ay * v.y(), v.z()).normalize();
        float squared = stretched.x() * stretched.x() + stretched.y() * stretched.y();
        Vector3f t1 = squared > 0.0f
                ? new Vector3f(-stretched.y(), stretched.x(), 0).scale(1 / (float) Math.sqrt(squared))
                : new Vector3f(1, 0, 0);
        Vector3f t2 = stretched.cross(t1);
        float r = (float) Math.sqrt(first);
        float angle = 2 * PI * second;
        float p1 = r * (float) Math.cos(angle);
        float p2 = r * (float) Math.sin(angle);
        float s = 0.5f * (1 + stretched.z());
        p2 = (1 - s) * (float) Math.sqrt(Math.max(1 - p1 * p1, 0)) + s * p2;
        Vector3f n = t1.scale(p1).add(t2.scale(p2))
                .add(stretched.scale((float) Math.sqrt(Math.max(1 - p1 * p1 - p2 * p2, 0))));
        return new Vector3f(ax * n.x(), ay * n.y(), Math.max(n.z(), 1e-6f)).normalize();
    }

    /** What the highlight reflects of light from a direction seen at this angle to the facet. */
    private Vector3f fresnelAt(float cosine) {
        if (leaving) {
            float eta = ior; // from the glass into the air
            float sine = eta * eta * (1 - cosine * cosine);
            if (sine >= 1.0f) {
                return Vector3f.ONE;
            }
            float other = (float) Math.sqrt(1 - sine);
            float s = (eta * cosine - other) / (eta * cosine + other);
            float p = (cosine - eta * other) / (cosine + eta * other);
            float f = 0.5f * (s * s + p * p);
            return new Vector3f(f, f, f);
        }
        float x = 1 - cosine;
        float fifth = x * x * x * x * x;
        return new Vector3f(f0.x() + (f90 - f0.x()) * fifth, f0.y() + (f90 - f0.y()) * fifth,
                f0.z() + (f90 - f0.z()) * fifth);
    }

    private float distribution(Vector3f h) {
        float x = h.x() / ax;
        float y = h.y() / ay;
        float k = x * x + y * y + h.z() * h.z();
        return 1.0f / (PI * ax * ay * k * k);
    }

    private float lambda(Vector3f v) {
        float x = ax * v.x();
        float y = ay * v.y();
        return 0.5f * ((float) Math.sqrt(1 + (x * x + y * y) / Math.max(v.z() * v.z(), 1e-12f)) - 1);
    }

    /** GGX with height-correlated Smith visibility. */
    private float ggx(Vector3f l) {
        Vector3f h = view.add(l).normalize();
        float forView = l.z() * new Vector3f(ax * view.x(), ay * view.y(), view.z()).length();
        float forLight = view.z() * new Vector3f(ax * l.x(), ay * l.y(), l.z()).length();
        return distribution(h) * 0.5f / Math.max(forView + forLight, 1e-5f);
    }

    /** The diffuse base with the sheen on it, for light from all around. */
    private Vector3f scattered(Vector3f l) {
        Vector3f base = Colors.multiply(diffuseColor, Vector3f.ONE.subtract(reflectance))
                .scale(belowCoat * belowSheen / PI);
        return belowSheen < 1.0f ? base.add(fibres(l).scale(belowCoat)) : base;
    }

    private Vector3f diffuseBrdf(Vector3f l) {
        Vector3f h = view.add(l).normalize();
        float nol = Math.max(l.z(), 0.0f);
        float nov = view.z();
        float loh = Math.clamp(l.dot(h), 0.0f, 1.0f);
        float edgeL = pow5(1 - nol);
        float edgeV = pow5(1 - nov);
        float retro = loh * loh * roughness;
        float grazing = 0.5f + 2 * retro;
        float hard = (1 + (grazing - 1) * edgeL) * (1 + (grazing - 1) * edgeV);
        float flattened = (1 + (retro - 1) * edgeL) * (1 + (retro - 1) * edgeV);
        float soft = 1.25f * (flattened * (1.0f / Math.max(nol + nov, 0.1f) - 0.5f) + 0.5f);
        Vector3f result = diffuseColor.scale(belowSheen * (hard + (soft - hard) * subsurface) / PI);
        if (belowSheen < 1.0f) {
            result = result.add(fibres(l));
        }
        return result.scale(belowCoat);
    }

    /** The sheen (Estevez and Kulla, 2017). */
    private Vector3f fibres(Vector3f l) {
        Vector3f h = view.add(l).normalize();
        float nol = Math.max(l.z(), 0.0f);
        float power = 1.0f / (sheenRoughness * sheenRoughness);
        float amount = (2 + power) * (float) Math.pow(h.x() * h.x() + h.y() * h.y(), 0.5f * power) / (2 * PI);
        return sheen.scale(amount / (4 * Math.max(nol + view.z() - nol * view.z(), 0.05f)));
    }

    private float coatBrdf(Vector3f l) {
        float nol = coatNormal.dot(l);
        Vector3f h = toViewer.add(l).normalize();
        float noh = coatNormal.dot(h);
        float alpha = coatRoughness * coatRoughness;
        float k = (1 - noh * noh) / (alpha * alpha) + noh * noh;
        float d = 1.0f / (PI * alpha * alpha * k * k);
        float mixed = 2 * nol * coatNoV + (nol + coatNoV - 2 * nol * coatNoV) * alpha;
        float visibility = 0.5f / Math.max(mixed, 1e-5f);
        return clearcoat * d * visibility * schlick(COAT_F0, Math.clamp(l.dot(h), 0.0f, 1.0f));
    }

    /** As {@code environmentBrdf}: what the highlight reflects of light from all around (Karis). */
    private Vector3f environmentBrdf(float nov) {
        float rx = -roughness * 1.0f + 1.0f;
        float ry = -0.0275f * roughness + 0.0425f;
        float a004 = Math.min(rx * rx, (float) Math.pow(2, -9.28f * nov)) * rx + ry;
        float scale = -1.04f * a004 - 0.572f * roughness + 1.04f;
        float bias = 1.04f * a004 + 0.022f * roughness - 0.04f;
        return new Vector3f(f0.x() * scale + f90 * bias, f0.y() * scale + f90 * bias, f0.z() * scale + f90 * bias);
    }

    /** The share of the light that the material sends straight back or lets through, for the denoiser. */
    Vector3f albedo() {
        Vector3f color = diffuseColor.add(f0.scale(1 - Colors.largest(diffuseColor)));
        return transmission > 0.0f ? Vector3f.ONE : color;
    }

    /** Whether what the point shows is mostly a sharp image of something else: a mirror or clear glass. */
    boolean isSharp() {
        return roughness < SHARP && Colors.largest(diffuseColor) * (1 - transmission) < 0.1f;
    }

    private Vector3f toLocal(Vector3f world) {
        return new Vector3f(world.dot(tangent), world.dot(bitangent), world.dot(normal));
    }

    private Vector3f toWorld(Vector3f local) {
        return tangent.scale(local.x()).add(bitangent.scale(local.y())).add(normal.scale(local.z()));
    }

    private static Vector3f mix(Vector3f a, Vector3f b, float t) {
        return a.scale(1 - t).add(b.scale(t));
    }

    private static float pow5(float x) {
        float x2 = x * x;
        return x2 * x2 * x;
    }

    private static float schlick(float f0, float cosine) {
        return f0 + (1 - f0) * pow5(1 - cosine);
    }

    private static float sheenAlbedo(float nov, float roughness) {
        float slope = -0.641f - (0.768f + 0.115f / roughness) / roughness;
        return Math.min((float) Math.exp(slope * nov - 0.8f + 0.306f / roughness), 1.0f);
    }
}
