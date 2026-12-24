package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;
import static com.simplerender.trace.nodes.GlslMath.mix;

import com.simplerender.asset.node.NodeValue;
import com.simplerender.math.Vector3f;
import java.util.List;

/** The Converter nodes. */
final class ConverterNodes {
    private interface Operation {
        float apply(float a, float b, float c);
    }

    private ConverterNodes() {
    }

    static void compile(NodeCompiler c) {
        switch (c.node().type()) {
            case MATH -> math(c);
            case MAP_RANGE -> mapRange(c);
            case CLAMP -> {
                int value = c.in("Value");
                int min = c.in("Min");
                int max = c.in("Max");
                int out = c.out("Result");
                c.step((p, r) -> r.set(out, Math.min(Math.max(r.get(value), r.get(min)), r.get(max))));
            }
            case COLOR_RAMP -> ramp(c);
            case RGB_TO_BW -> {
                int color = c.in("Color");
                int out = c.out("Val");
                c.step((p, r) -> r.set(out,
                        ColorMath.luminance(r.get(color), r.get(color + 1), r.get(color + 2))));
            }
            case SEPARATE_COLOR -> separate(c, "Color", "Red", "Green", "Blue");
            case SEPARATE_XYZ -> separate(c, "Vector", "X", "Y", "Z");
            case COMBINE_COLOR -> combine(c, "Red", "Green", "Blue", "Color");
            case COMBINE_XYZ -> combine(c, "X", "Y", "Z", "Vector");
            default -> throw new IllegalStateException("Not a converter node: " + c.node().type());
        }
    }

    /** The outputs are the three places of the input's register. */
    private static void separate(NodeCompiler c, String input, String x, String y, String z) {
        int vector = c.in(input);
        int first = c.out(x);
        int second = c.out(y);
        int third = c.out(z);
        c.step((p, r) -> {
            r.set(first, r.get(vector));
            r.set(second, r.get(vector + 1));
            r.set(third, r.get(vector + 2));
        });
    }

    private static void combine(NodeCompiler c, String x, String y, String z, String output) {
        int first = c.in(x);
        int second = c.in(y);
        int third = c.in(z);
        int out = c.out(output);
        c.step((p, r) -> r.set(out, r.get(first), r.get(second), r.get(third)));
    }

    private static void math(NodeCompiler c) {
        int operands = c.node().shownInputs().size();
        int a = c.in("Value");
        int b = operands > 1 ? c.in("Value 2") : a;
        int d = operands > 2 ? c.in("Value 3") : a;
        Operation operation = operation(c.node().choice("Operation"));
        boolean clamped = c.toggle("Clamp");
        int out = c.out("Value");
        c.step((p, r) -> {
            float result = operation.apply(r.get(a), r.get(b), r.get(d));
            r.set(out, clamped ? clamp(result, 0.0f, 1.0f) : result);
        });
    }

    private static Operation operation(String name) {
        return switch (name) {
            case "Add" -> (a, b, c) -> a + b;
            case "Subtract" -> (a, b, c) -> a - b;
            case "Multiply" -> (a, b, c) -> a * b;
            case "Divide" -> (a, b, c) -> divide(a, b);
            case "Multiply Add" -> (a, b, c) -> a * b + c;
            case "Power" -> (a, b, c) -> power(a, b);
            case "Logarithm" -> (a, b, c) -> a > 0.0f && b > 0.0f && b != 1.0f
                    ? (float) Math.log(a) / (float) Math.log(b) : 0.0f;
            case "Square Root" -> (a, b, c) -> a >= 0.0f ? (float) Math.sqrt(a) : 0.0f;
            case "Absolute" -> (a, b, c) -> Math.abs(a);
            case "Minimum" -> (a, b, c) -> Math.min(a, b);
            case "Maximum" -> (a, b, c) -> Math.max(a, b);
            case "Less Than" -> (a, b, c) -> a < b ? 1.0f : 0.0f;
            case "Greater Than" -> (a, b, c) -> a > b ? 1.0f : 0.0f;
            case "Sign" -> (a, b, c) -> Math.signum(a);
            case "Round" -> (a, b, c) -> (float) Math.floor(a + 0.5f);
            case "Floor" -> (a, b, c) -> (float) Math.floor(a);
            case "Ceil" -> (a, b, c) -> (float) Math.ceil(a);
            case "Fraction" -> (a, b, c) -> GlslMath.fract(a);
            case "Modulo" -> (a, b, c) -> modulo(a, b);
            case "Sine" -> (a, b, c) -> (float) Math.sin(a);
            case "Cosine" -> (a, b, c) -> (float) Math.cos(a);
            case "Tangent" -> (a, b, c) -> finite((float) Math.tan(a));
            default -> throw new IllegalStateException("Unknown operation: " + name);
        };
    }

    /** 0 instead of an undefined result, as the other functions here. */
    private static float divide(float a, float b) {
        return b == 0.0f ? 0.0f : a / b;
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0.0f;
    }

    private static float power(float a, float b) {
        if (a >= 0.0f) {
            return finite((float) Math.pow(a, b));
        }
        if (GlslMath.fract(b) != 0.0f) {
            return 0.0f;
        }
        return finite((float) Math.pow(-a, b) * (GlslMath.mod(b, 2.0f) == 0.0f ? 1.0f : -1.0f));
    }

    /** Keeps the sign of {@code a}: {@code a - b * trunc(a / b)}. */
    private static float modulo(float a, float b) {
        if (b == 0.0f) {
            return 0.0f;
        }
        float quotient = a / b;
        return a - b * (float) (quotient < 0.0f ? Math.ceil(quotient) : Math.floor(quotient));
    }

    private static void mapRange(NodeCompiler c) {
        int value = c.in("Value");
        int fromMin = c.in("From Min");
        int fromMax = c.in("From Max");
        int toMin = c.in("To Min");
        int toMax = c.in("To Max");
        int interpolation = c.choiceIndex("Interpolation");
        boolean clamped = c.toggle("Clamp");
        int out = c.out("Result");
        c.step((p, r) -> {
            float t = divide(r.get(value) - r.get(fromMin), r.get(fromMax) - r.get(fromMin));
            if (interpolation != 0) {
                t = clamp(t, 0.0f, 1.0f);
                t = interpolation == 1 ? t * t * (3.0f - 2.0f * t) : t * t * t * (t * (t * 6.0f - 15.0f) + 10.0f);
            }
            float low = r.get(toMin);
            float high = r.get(toMax);
            float result = low + t * (high - low);
            r.set(out, clamped ? clamp(result, Math.min(low, high), Math.max(low, high)) : result);
        });
    }

    private static void ramp(NodeCompiler c) {
        NodeValue.Ramp ramp = (NodeValue.Ramp) c.node().setting("Ramp");
        List<NodeValue.Ramp.Stop> stops = ramp.stops();
        float[] positions = new float[stops.size()];
        float[] colors = new float[stops.size() * 4];
        for (int i = 0; i < stops.size(); i++) {
            NodeValue.Ramp.Stop stop = stops.get(i);
            positions[i] = stop.position();
            Vector3f color = stop.color();
            colors[4 * i] = color.x();
            colors[4 * i + 1] = color.y();
            colors[4 * i + 2] = color.z();
            colors[4 * i + 3] = stop.alpha();
        }
        boolean constant = ramp.interpolation().equals("Constant");
        boolean ease = ramp.interpolation().equals("Ease");
        int fac = c.in("Fac");
        int color = c.out("Color");
        int alpha = c.out("Alpha");
        c.step((p, r) -> {
            float x = clamp(r.get(fac), 0.0f, 1.0f);
            // The first stop that lies right of x.
            int right = 0;
            while (right < positions.length && !(x < positions[right])) {
                right++;
            }
            int from = Math.max(right - 1, 0);
            int to = Math.min(right, positions.length - 1);
            float t = 0.0f;
            if (from != to && !constant) {
                t = (x - positions[from]) / Math.max(positions[to] - positions[from], 1e-6f);
                if (ease) {
                    t = clamp(t, 0.0f, 1.0f);
                    t = t * t * (3.0f - 2.0f * t);
                }
            }
            for (int i = 0; i < 3; i++) {
                r.set(color + i, mix(colors[4 * from + i], colors[4 * to + i], t));
            }
            r.set(alpha, mix(colors[4 * from + 3], colors[4 * to + 3], t));
        });
    }
}
