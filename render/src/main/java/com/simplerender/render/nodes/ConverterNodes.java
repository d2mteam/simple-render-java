package com.simplerender.render.nodes;

import com.simplerender.asset.node.NodeValue;
import java.util.List;

/** GLSL for the Converter nodes. */
final class ConverterNodes {
    private ConverterNodes() {
    }

    static void write(NodeContext c) {
        switch (c.node().type()) {
            case MATH -> math(c);
            case MAP_RANGE -> mapRange(c);
            case CLAMP -> c.out("Result", "min(max(%s, %s), %s)".formatted(c.in("Value"), c.in("Min"), c.in("Max")));
            case COLOR_RAMP -> ramp(c);
            case RGB_TO_BW -> c.out("Val", "nodeLuminance(" + c.in("Color") + ")");
            case SEPARATE_COLOR -> {
                String color = c.temporary("color");
                c.line("vec3 %s = %s;", color, c.in("Color"));
                c.out("Red", color + ".x");
                c.out("Green", color + ".y");
                c.out("Blue", color + ".z");
            }
            case COMBINE_COLOR ->
                    c.out("Color", "vec3(%s, %s, %s)".formatted(c.in("Red"), c.in("Green"), c.in("Blue")));
            case SEPARATE_XYZ -> {
                String vector = c.temporary("vector");
                c.line("vec3 %s = %s;", vector, c.in("Vector"));
                c.out("X", vector + ".x");
                c.out("Y", vector + ".y");
                c.out("Z", vector + ".z");
            }
            case COMBINE_XYZ -> c.out("Vector", "vec3(%s, %s, %s)".formatted(c.in("X"), c.in("Y"), c.in("Z")));
            default -> throw new IllegalStateException("Not a converter node: " + c.node().type());
        }
    }

    private static void math(NodeContext c) {
        int operands = c.node().shownInputs().size();
        String a = c.in("Value");
        String b = operands > 1 ? c.in("Value 2") : null;
        String d = operands > 2 ? c.in("Value 3") : null;
        String result = switch (c.node().choice("Operation")) {
            case "Add" -> "(%s + %s)".formatted(a, b);
            case "Subtract" -> "(%s - %s)".formatted(a, b);
            case "Multiply" -> "(%s * %s)".formatted(a, b);
            case "Divide" -> "nodeDivide(%s, %s)".formatted(a, b);
            case "Multiply Add" -> "(%s * %s + %s)".formatted(a, b, d);
            case "Power" -> "nodePower(%s, %s)".formatted(a, b);
            case "Logarithm" -> "nodeLog(%s, %s)".formatted(a, b);
            case "Square Root" -> "nodeSqrt(" + a + ")";
            case "Absolute" -> "abs(" + a + ")";
            case "Minimum" -> "min(%s, %s)".formatted(a, b);
            case "Maximum" -> "max(%s, %s)".formatted(a, b);
            case "Less Than" -> "(%s < %s ? 1.0 : 0.0)".formatted(a, b);
            case "Greater Than" -> "(%s > %s ? 1.0 : 0.0)".formatted(a, b);
            case "Sign" -> "sign(" + a + ")";
            case "Round" -> "floor(" + a + " + 0.5)";
            case "Floor" -> "floor(" + a + ")";
            case "Ceil" -> "ceil(" + a + ")";
            case "Fraction" -> "fract(" + a + ")";
            case "Modulo" -> "nodeModulo(%s, %s)".formatted(a, b);
            case "Sine" -> "sin(" + a + ")";
            case "Cosine" -> "cos(" + a + ")";
            default -> "nodeTangent(" + a + ")";
        };
        c.out("Value", c.toggle("Clamp") ? "clamp(" + result + ", 0.0, 1.0)" : result);
    }

    private static void mapRange(NodeContext c) {
        String value = c.in("Value");
        String fromMin = c.in("From Min");
        String fromMax = c.in("From Max");
        String toMin = c.in("To Min");
        String toMax = c.in("To Max");
        String interpolation = c.node().choice("Interpolation");
        String t = c.temporary("t");
        c.line("float %s = nodeDivide(%s - %s, %s - %s);", t, value, fromMin, fromMax, fromMin);
        if (!interpolation.equals("Linear")) {
            c.line("%1$s = clamp(%1$s, 0.0, 1.0);", t);
            c.line(interpolation.equals("Smooth Step") ? "%1$s = %1$s * %1$s * (3.0 - 2.0 * %1$s);"
                    : "%1$s = %1$s * %1$s * %1$s * (%1$s * (%1$s * 6.0 - 15.0) + 10.0);", t);
        }
        String result = "(%1$s + %2$s * (%3$s - %1$s))".formatted(toMin, t, toMax);
        String clamped = "clamp(%1$s, min(%2$s, %3$s), max(%2$s, %3$s))".formatted(result, toMin, toMax);
        c.out("Result", c.toggle("Clamp") ? clamped : result);
    }

    /** Every stop's position and colour are numbers of the pool; only the count and interpolation are code. */
    private static void ramp(NodeContext c) {
        NodeValue.Ramp ramp = (NodeValue.Ramp) c.node().setting("Ramp");
        List<NodeValue.Ramp.Stop> stops = ramp.stops();
        String[] position = new String[stops.size()];
        String[] color = new String[stops.size()];
        for (int i = 0; i < stops.size(); i++) {
            NodeValue.Ramp.Stop stop = stops.get(i);
            position[i] = c.constants().scalar(stop.position());
            color[i] = c.constants().vec4(stop.color().x(), stop.color().y(), stop.color().z(), stop.alpha());
        }
        String fac = c.temporary("fac");
        String result = c.temporary("ramp");
        c.line("float %s = clamp(%s, 0.0, 1.0);", fac, c.in("Fac"));
        c.line("vec4 %s;", result);
        c.line("if (%s < %s) {", fac, position[0]);
        c.line("    %s = %s;", result, color[0]);
        for (int i = 0; i + 1 < stops.size(); i++) {
            String blend = "(%s - %s) / max(%s - %s, 1e-6)".formatted(fac, position[i], position[i + 1], position[i]);
            String colour = switch (ramp.interpolation()) {
                case "Constant" -> color[i];
                case "Ease" -> "mix(%s, %s, smoothstep(0.0, 1.0, %s))".formatted(color[i], color[i + 1], blend);
                default -> "mix(%s, %s, %s)".formatted(color[i], color[i + 1], blend);
            };
            c.line("} else if (%s < %s) {", fac, position[i + 1]);
            c.line("    %s = %s;", result, colour);
        }
        c.line("} else {");
        c.line("    %s = %s;", result, color[stops.size() - 1]);
        c.line("}");
        c.out("Color", result + ".rgb");
        c.out("Alpha", result + ".a");
    }
}
