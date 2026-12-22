package com.simplerender.render.nodes;

/** GLSL for the Color nodes. */
final class ColorNodes {
    private ColorNodes() {
    }

    static void write(NodeContext c) {
        c.use("nodes/color.glsl");
        switch (c.node().type()) {
            case MIX_COLOR -> {
                String factor = c.in("Factor");
                String a = c.in("A");
                String b = c.in("B");
                String mixed = "mix(%1$s, nodeBlend(%2$d, %1$s, %3$s), clamp(%4$s, 0.0, 1.0))"
                        .formatted(a, c.choiceIndex("Blending"), b, factor);
                c.out("Result", c.toggle("Clamp Result") ? "clamp(" + mixed + ", 0.0, 1.0)" : mixed);
            }
            case INVERT -> {
                String fac = c.in("Fac");
                String color = c.in("Color");
                c.out("Color", "mix(%1$s, 1.0 - %1$s, clamp(%2$s, 0.0, 1.0))".formatted(color, fac));
            }
            case HUE_SATURATION -> {
                String hue = c.in("Hue");
                String saturation = c.in("Saturation");
                String value = c.in("Value");
                String fac = c.in("Fac");
                String color = c.in("Color");
                String hsv = c.temporary("hsv");
                c.line("vec3 %s = nodeRgbToHsv(%s);", hsv, color);
                c.line("%1$s = vec3(fract(%1$s.x + %2$s - 0.5), clamp(%1$s.y * %3$s, 0.0, 1.0), %1$s.z * %4$s);",
                        hsv, hue, saturation, value);
                c.out("Color", "mix(%s, nodeHsvToRgb(%s), clamp(%s, 0.0, 1.0))".formatted(color, hsv, fac));
            }
            case BRIGHT_CONTRAST -> {
                String color = c.in("Color");
                String bright = c.in("Bright");
                String contrast = c.in("Contrast");
                c.out("Color",
                        "max((1.0 + %2$s) * %1$s + (%3$s - %2$s * 0.5), 0.0)".formatted(color, contrast, bright));
            }
            default -> throw new IllegalStateException("Not a colour node: " + c.node().type());
        }
    }
}
