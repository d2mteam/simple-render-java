package com.simplerender.render.nodes;

/** GLSL for the Input nodes. */
final class InputNodes {
    private InputNodes() {
    }

    static void write(NodeContext c) {
        switch (c.node().type()) {
            case TEXTURE_COORDINATE -> {
                c.out("UV", "vec3(vUv0, 0.0)");
                c.out("Normal", "gNormal");
                c.out("Object", "vObjectPosition");
            }
            case UV_MAP -> c.out("UV", c.node().choice("UV Map").equals("UV") ? "vec3(vUv0, 0.0)" : "vec3(vUv1, 0.0)");
            case GEOMETRY -> {
                c.out("Position", "vWorldPosition");
                c.out("Normal", "gNormal");
                c.out("Incoming", "nodeViewDirection()");
                c.out("Backfacing", "(gSide < 0.0 ? 1.0 : 0.0)");
            }
            case FRESNEL -> c.out("Fac", "nodeFresnel(abs(dot(nodeNormalize(%s), nodeViewDirection())), max(%s, 1.0))"
                    .formatted(c.in("Normal"), c.in("IOR")));
            case LAYER_WEIGHT -> {
                String normal = c.in("Normal");
                String blend = c.in("Blend");
                c.out("Fresnel", "nodeLayerFresnel(%s, %s)".formatted(normal, blend));
                c.out("Facing", "nodeLayerFacing(%s, %s)".formatted(normal, blend));
            }
            case VALUE -> c.out("Value", c.number("Value"));
            case RGB -> c.out("Color", c.color("Color"));
            default -> throw new IllegalStateException("Not an input node: " + c.node().type());
        }
    }
}
