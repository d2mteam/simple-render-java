package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;
import static com.simplerender.trace.nodes.GlslMath.mix;

import com.simplerender.asset.node.NodeValue;
import com.simplerender.math.Vector3f;
import com.simplerender.trace.Surface;
import com.simplerender.trace.SurfacePoint;

/**
 * The Shader nodes. A shader is a {@link Surface}: every BSDF fills in the fields that it has and leaves the rest
 * black, matt and opaque. A surface is not changed after its step, so several nodes can read it.
 */
final class ShaderNodes {
    private ShaderNodes() {
    }

    static void compile(NodeCompiler c) {
        switch (c.node().type()) {
            case PRINCIPLED_BSDF -> principled(c);
            case DIFFUSE_BSDF -> {
                int color = c.in("Color");
                int normal = c.in("Normal");
                int out = c.out("BSDF");
                c.step((p, r) -> {
                    Surface s = new Surface(p);
                    s.baseColor = r.vector(color);
                    s.normal = normalize(r.vector(normal), p);
                    r.surfaces()[out] = s;
                });
            }
            case GLOSSY_BSDF -> {
                int color = c.in("Color");
                int roughness = c.in("Roughness");
                int normal = c.in("Normal");
                int out = c.out("BSDF");
                c.step((p, r) -> {
                    Surface s = new Surface(p);
                    s.baseColor = r.vector(color);
                    s.metallic = 1.0f;
                    s.roughness = clamp(r.get(roughness), 0.0f, 1.0f);
                    s.normal = normalize(r.vector(normal), p);
                    r.surfaces()[out] = s;
                });
            }
            case GLASS_BSDF -> {
                int color = c.in("Color");
                int roughness = c.in("Roughness");
                int ior = c.in("IOR");
                int normal = c.in("Normal");
                int out = c.out("BSDF");
                c.step((p, r) -> {
                    Surface s = new Surface(p);
                    s.baseColor = r.vector(color);
                    s.roughness = clamp(r.get(roughness), 0.0f, 1.0f);
                    s.transmission = 1.0f;
                    s.ior = Math.max(r.get(ior), 1.0f);
                    s.normal = normalize(r.vector(normal), p);
                    r.surfaces()[out] = s;
                });
            }
            case EMISSION -> {
                int color = c.in("Color");
                int strength = c.in("Strength");
                int out = c.out("Emission");
                c.step((p, r) -> {
                    Surface s = new Surface(p);
                    s.emission = r.vector(color).scale(r.get(strength));
                    r.surfaces()[out] = s;
                });
            }
            case TRANSPARENT_BSDF -> {
                int out = c.out("BSDF");
                c.step((p, r) -> {
                    Surface s = new Surface(p);
                    s.opacity = 0.0f;
                    r.surfaces()[out] = s;
                });
            }
            case MIX_SHADER -> {
                int first = c.in("Shader");
                int second = c.in("Shader 2");
                int fac = c.in("Fac");
                int out = c.out("Shader");
                c.step((p, r) -> r.surfaces()[out] =
                        mixed(p, r.surface(first), r.surface(second), clamp(r.get(fac), 0.0f, 1.0f)));
            }
            default -> throw new IllegalStateException("Not a shader node: " + c.node().type());
        }
    }

    /** Occlusion is left out: a path tracer finds what hides the environment by itself. */
    private static void principled(NodeCompiler c) {
        int baseColor = c.in("Base Color");
        int metallic = c.in("Metallic");
        int roughness = c.in("Roughness");
        int alpha = c.in("Alpha");
        int normal = c.in("Normal");
        int subsurface = c.in("Subsurface");
        int specular = c.in("Specular");
        int specularTint = c.in("Specular Tint");
        int anisotropic = c.in("Anisotropic");
        int rotation = c.in("Anisotropic Rotation");
        int sheen = c.in("Sheen");
        int sheenRoughness = c.in("Sheen Roughness");
        int sheenTint = c.in("Sheen Tint");
        int clearcoat = c.in("Clearcoat");
        int clearcoatRoughness = c.in("Clearcoat Roughness");
        int transmission = c.in("Transmission");
        int ior = c.in("IOR");
        int emissionColor = c.in("Emission Color");
        int emissionStrength = c.in("Emission Strength");
        boolean bentNormal = !c.isUnlinked("Normal");
        boolean turned = !c.isUnlinked("Anisotropic Rotation")
                || !c.node().input("Anisotropic Rotation").equals(new NodeValue.Scalar(0.0f));
        int out = c.out("BSDF");
        c.step((p, r) -> {
            Surface s = new Surface(p);
            s.baseColor = r.vector(baseColor);
            s.metallic = clamp(r.get(metallic), 0.0f, 1.0f);
            s.roughness = clamp(r.get(roughness), 0.0f, 1.0f);
            s.opacity = clamp(r.get(alpha), 0.0f, 1.0f);
            if (bentNormal) {
                s.normal = normalize(r.vector(normal), p);
            }
            s.subsurface = clamp(r.get(subsurface), 0.0f, 1.0f);
            s.specular = Math.max(r.get(specular), 0.0f);
            s.specularTint = clamp(r.get(specularTint), 0.0f, 1.0f);
            s.anisotropic = clamp(r.get(anisotropic), 0.0f, 1.0f);
            if (turned) {
                s.tangent = tangentAt(p, r.get(rotation));
            }
            float sheenAmount = clamp(r.get(sheen), 0.0f, 1.0f);
            if (sheenAmount > 0.0f) {
                s.sheen = r.vector(sheenTint).scale(sheenAmount);
            }
            s.sheenRoughness = clamp(r.get(sheenRoughness), 0.0f, 1.0f);
            s.clearcoat = clamp(r.get(clearcoat), 0.0f, 1.0f);
            s.clearcoatRoughness = clamp(r.get(clearcoatRoughness), 0.0f, 1.0f);
            s.transmission = clamp(r.get(transmission), 0.0f, 1.0f);
            s.ior = Math.max(r.get(ior), 1.0f);
            float strength = r.get(emissionStrength);
            if (strength != 0.0f) {
                s.emission = r.vector(emissionColor).scale(strength);
            }
            r.surfaces()[out] = s;
        });
    }

    /** A unit vector; the surface normal where there is no direction. */
    private static Vector3f normalize(Vector3f vector, SurfacePoint point) {
        return vector.dot(vector) > 1e-12f ? vector.normalize() : point.faceNormal();
    }

    /** The direction this many degrees counter-clockwise from the right side of the image, along the surface. */
    private static Vector3f tangentAt(SurfacePoint point, float degrees) {
        double angle = Math.toRadians(degrees);
        return point.tangent().scale((float) Math.cos(angle)).add(point.bitangent().scale((float) Math.sin(angle)));
    }

    private static Surface mixed(SurfacePoint point, Surface a, Surface b, float t) {
        Surface s = new Surface(point);
        Vector3f normal = mix(a.normal, b.normal, t);
        s.normal = normal.dot(normal) > 1e-8f ? normal.normalize() : a.normal;
        s.baseColor = mix(a.baseColor, b.baseColor, t);
        s.opacity = mix(a.opacity, b.opacity, t);
        s.metallic = mix(a.metallic, b.metallic, t);
        s.roughness = mix(a.roughness, b.roughness, t);
        s.specular = mix(a.specular, b.specular, t);
        s.specularTint = mix(a.specularTint, b.specularTint, t);
        s.subsurface = mix(a.subsurface, b.subsurface, t);
        s.anisotropic = mix(a.anisotropic, b.anisotropic, t);
        s.tangent = mix(a.tangent, b.tangent, t);
        s.sheen = mix(a.sheen, b.sheen, t);
        s.sheenRoughness = mix(a.sheenRoughness, b.sheenRoughness, t);
        s.clearcoat = mix(a.clearcoat, b.clearcoat, t);
        s.clearcoatRoughness = mix(a.clearcoatRoughness, b.clearcoatRoughness, t);
        s.transmission = mix(a.transmission, b.transmission, t);
        s.ior = mix(a.ior, b.ior, t);
        s.emission = mix(a.emission, b.emission, t);
        return s;
    }
}
