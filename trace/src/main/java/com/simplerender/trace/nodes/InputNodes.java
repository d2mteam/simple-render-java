package com.simplerender.trace.nodes;

import com.simplerender.math.Vector3f;

/** The Input nodes. */
final class InputNodes {
    private InputNodes() {
    }

    static void compile(NodeCompiler c) {
        switch (c.node().type()) {
            case TEXTURE_COORDINATE -> {
                int uv = c.out("UV");
                int normal = c.out("Normal");
                int object = c.out("Object");
                c.step((p, r) -> {
                    r.set(uv, p.u0(), p.v0(), 0.0f);
                    r.set(normal, p.faceNormal());
                    r.set(object, p.objectPosition());
                });
            }
            case UV_MAP -> {
                boolean first = c.node().choice("UV Map").equals("UV");
                int uv = c.out("UV");
                c.step((p, r) -> r.set(uv, first ? p.u0() : p.u1(), first ? p.v0() : p.v1(), 0.0f));
            }
            case GEOMETRY -> {
                int position = c.out("Position");
                int normal = c.out("Normal");
                int incoming = c.out("Incoming");
                int backfacing = c.out("Backfacing");
                c.step((p, r) -> {
                    r.set(position, p.position());
                    r.set(normal, p.faceNormal());
                    r.set(incoming, p.toViewer());
                    r.set(backfacing, p.side() < 0.0f ? 1.0f : 0.0f);
                });
            }
            case FRESNEL -> {
                int normal = c.in("Normal");
                int ior = c.in("IOR");
                int fac = c.out("Fac");
                c.step((p, r) -> r.set(fac, fresnel(facing(r.vector(normal), p.faceNormal(), p.toViewer()),
                        Math.max(r.get(ior), 1.0f))));
            }
            case LAYER_WEIGHT -> layerWeight(c);
            case VALUE -> {
                float value = c.number("Value");
                int slot = c.out("Value");
                c.step((p, r) -> r.set(slot, value));
            }
            case RGB -> {
                Vector3f color = c.color("Color");
                int slot = c.out("Color");
                c.step((p, r) -> r.set(slot, color));
            }
            default -> throw new IllegalStateException("Not an input node: " + c.node().type());
        }
    }

    private static void layerWeight(NodeCompiler c) {
        int normal = c.in("Normal");
        int blend = c.in("Blend");
        int fresnel = c.out("Fresnel");
        int facing = c.out("Facing");
        c.step((p, r) -> {
            float cosine = facing(r.vector(normal), p.faceNormal(), p.toViewer());
            float eta = Math.max(1.0f - r.get(blend), 0.00001f);
            r.set(fresnel, fresnel(cosine, 1.0f / eta));
            float b = GlslMath.clamp(r.get(blend), 0.0f, 0.99999f);
            b = b < 0.5f ? 2.0f * b : 0.5f / (1.0f - b);
            r.set(facing, 1.0f - (float) Math.pow(cosine, b));
        });
    }

    /** |N·V| for a normal of any length; {@code fallback} stands in for one without a direction. */
    private static float facing(Vector3f normal, Vector3f fallback, Vector3f toViewer) {
        Vector3f unit = normal.dot(normal) > 1e-12f ? normal.normalize() : fallback;
        return Math.abs(unit.dot(toViewer));
    }

    /** Dielectric Fresnel reflectance, as in Blender. */
    private static float fresnel(float cosine, float ior) {
        float c = GlslMath.clamp(cosine, 0.0f, 1.0f);
        float g = ior * ior - 1.0f + c * c;
        if (g <= 0.0f) {
            return 1.0f;
        }
        g = (float) Math.sqrt(g);
        float a = (g - c) / (g + c);
        float b = (c * (g + c) - 1.0f) / (c * (g - c) + 1.0f);
        return GlslMath.clamp(0.5f * a * a * (1.0f + b * b), 0.0f, 1.0f);
    }
}
