package com.simplerender.render.nodes;

/**
 * GLSL for the Shader nodes. A shader is a {@code Surface}: every BSDF fills in the fields that it has and
 * leaves the rest at {@code blackSurface()}: black, matt, opaque.
 */
final class ShaderNodes {
    private ShaderNodes() {
    }

    static void write(NodeContext c) {
        switch (c.node().type()) {
            case PRINCIPLED_BSDF -> {
                String s = c.out("BSDF", "blackSurface()");
                c.line("%s.baseColor = %s;", s, c.in("Base Color"));
                c.line("%s.metallic = clamp(%s, 0.0, 1.0);", s, c.in("Metallic"));
                c.line("%s.roughness = clamp(%s, 0.0, 1.0);", s, c.in("Roughness"));
                c.line("%s.opacity = clamp(%s, 0.0, 1.0);", s, c.in("Alpha"));
                c.line("%s.normal = nodeNormalize(%s);", s, c.in("Normal"));
                c.line("%s.subsurface = clamp(%s, 0.0, 1.0);", s, c.inOrZero("Subsurface"));
                c.line("%s.specular = max(%s, 0.0);", s, c.in("Specular"));
                c.line("%s.specularTint = clamp(%s, 0.0, 1.0);", s, c.in("Specular Tint"));
                c.line("%s.anisotropic = clamp(%s, 0.0, 1.0);", s, c.inOrZero("Anisotropic"));
                c.line("%s.tangent = tangentAt(%s);", s, c.in("Anisotropic Rotation"));
                c.line("%s.sheen = %s * clamp(%s, 0.0, 1.0);", s, c.in("Sheen Tint"), c.inOrZero("Sheen"));
                c.line("%s.sheenRoughness = clamp(%s, 0.0, 1.0);", s, c.in("Sheen Roughness"));
                c.line("%s.clearcoat = clamp(%s, 0.0, 1.0);", s, c.inOrZero("Clearcoat"));
                c.line("%s.clearcoatRoughness = clamp(%s, 0.0, 1.0);", s, c.in("Clearcoat Roughness"));
                c.line("%s.transmission = clamp(%s, 0.0, 1.0);", s, c.inOrZero("Transmission"));
                c.line("%s.ior = max(%s, 1.0);", s, c.in("IOR"));
                c.line("%s.emission = %s * %s;", s, c.in("Emission Color"), c.in("Emission Strength"));
                c.line("%s.occlusion = clamp(%s, 0.0, 1.0);", s, c.in("Occlusion"));
            }
            case DIFFUSE_BSDF -> {
                String s = c.out("BSDF", "blackSurface()");
                c.line("%s.baseColor = %s;", s, c.in("Color"));
                c.line("%s.normal = nodeNormalize(%s);", s, c.in("Normal"));
            }
            case GLOSSY_BSDF -> {
                String s = c.out("BSDF", "blackSurface()");
                c.line("%s.baseColor = %s;", s, c.in("Color"));
                c.line("%s.metallic = 1.0;", s);
                c.line("%s.roughness = clamp(%s, 0.0, 1.0);", s, c.in("Roughness"));
                c.line("%s.normal = nodeNormalize(%s);", s, c.in("Normal"));
            }
            case GLASS_BSDF -> {
                String s = c.out("BSDF", "blackSurface()");
                c.line("%s.baseColor = %s;", s, c.in("Color"));
                c.line("%s.roughness = clamp(%s, 0.0, 1.0);", s, c.in("Roughness"));
                c.line("%s.transmission = 1.0;", s);
                c.line("%s.ior = max(%s, 1.0);", s, c.in("IOR"));
                c.line("%s.normal = nodeNormalize(%s);", s, c.in("Normal"));
            }
            case EMISSION -> {
                String s = c.out("Emission", "blackSurface()");
                c.line("%s.emission = %s * %s;", s, c.in("Color"), c.in("Strength"));
            }
            case TRANSPARENT_BSDF -> {
                String s = c.out("BSDF", "blackSurface()");
                c.line("%s.opacity = 0.0;", s);
            }
            case MIX_SHADER -> c.out("Shader", "mixSurface(%s, %s, clamp(%s, 0.0, 1.0))"
                    .formatted(c.in("Shader"), c.in("Shader 2"), c.in("Fac")));
            default -> throw new IllegalStateException("Not a shader node: " + c.node().type());
        }
    }
}
