package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;
import static com.simplerender.trace.nodes.GlslMath.fract;
import static com.simplerender.trace.nodes.GlslMath.mix;

/** The Color nodes. */
final class ColorNodes {
    private ColorNodes() {
    }

    static void compile(NodeCompiler c) {
        switch (c.node().type()) {
            case MIX_COLOR -> mixColor(c);
            case INVERT -> {
                int fac = c.in("Fac");
                int color = c.in("Color");
                int out = c.out("Color");
                c.step((p, r) -> {
                    float t = clamp(r.get(fac), 0.0f, 1.0f);
                    for (int i = 0; i < 3; i++) {
                        float value = r.get(color + i);
                        r.set(out + i, mix(value, 1.0f - value, t));
                    }
                });
            }
            case HUE_SATURATION -> hueSaturation(c);
            case BRIGHT_CONTRAST -> {
                int color = c.in("Color");
                int bright = c.in("Bright");
                int contrast = c.in("Contrast");
                int out = c.out("Color");
                c.step((p, r) -> {
                    for (int i = 0; i < 3; i++) {
                        r.set(out + i, Math.max((1.0f + r.get(contrast)) * r.get(color + i)
                                + (r.get(bright) - r.get(contrast) * 0.5f), 0.0f));
                    }
                });
            }
            default -> throw new IllegalStateException("Not a colour node: " + c.node().type());
        }
    }

    private static void mixColor(NodeCompiler c) {
        int factor = c.in("Factor");
        int a = c.in("A");
        int b = c.in("B");
        int mode = c.choiceIndex("Blending");
        boolean clamped = c.toggle("Clamp Result");
        int out = c.out("Result");
        c.step((p, r) -> {
            float t = clamp(r.get(factor), 0.0f, 1.0f);
            for (int i = 0; i < 3; i++) {
                float value = mix(r.get(a + i), ColorMath.blend(mode, r.get(a + i), r.get(b + i)), t);
                r.set(out + i, clamped ? clamp(value, 0.0f, 1.0f) : value);
            }
        });
    }

    private static void hueSaturation(NodeCompiler c) {
        int hue = c.in("Hue");
        int saturation = c.in("Saturation");
        int value = c.in("Value");
        int fac = c.in("Fac");
        int color = c.in("Color");
        int out = c.out("Color");
        c.step((p, r) -> {
            float[] hsv = new float[3];
            ColorMath.rgbToHsv(r.get(color), r.get(color + 1), r.get(color + 2), hsv);
            float h = fract(hsv[0] + r.get(hue) - 0.5f);
            float s = clamp(hsv[1] * r.get(saturation), 0.0f, 1.0f);
            float v = hsv[2] * r.get(value);
            float t = clamp(r.get(fac), 0.0f, 1.0f);
            for (int i = 0; i < 3; i++) {
                r.set(out + i, mix(r.get(color + i), ColorMath.hsvToRgb(h, s, v, i), t));
            }
        });
    }
}
