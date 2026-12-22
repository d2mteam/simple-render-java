package com.simplerender.render.nodes;

/** GLSL for the Vector nodes. */
final class VectorNodes {
    private VectorNodes() {
    }

    static void write(NodeContext c) {
        switch (c.node().type()) {
            case MAPPING -> {
                int type = c.choiceIndex("Type");
                String vector = c.in("Vector");
                String location = type >= 2 ? "vec3(0.0)" : c.in("Location"); // hidden for Vector and Normal
                c.out("Vector", "nodeMapping(%d, %s, %s, %s, %s)".formatted(type, vector, location, c.in("Rotation"),
                        c.in("Scale")));
            }
            case NORMAL_MAP -> c.out("Normal", "nodeNormalMap(%s, %s, %d)".formatted(c.in("Color"), c.in("Strength"),
                    c.choiceIndex("UV Map")));
            case BUMP -> c.out("Normal", "nodeBump(%s, clamp(%s, 0.0, 1.0), %s, %b, %s)".formatted(c.in("Height"),
                    c.in("Strength"), c.in("Distance"), c.toggle("Invert"), c.in("Normal")));
            case VECTOR_MATH -> vectorMath(c);
            default -> throw new IllegalStateException("Not a vector node: " + c.node().type());
        }
    }

    private static void vectorMath(NodeContext c) {
        String operation = c.node().choice("Operation");
        String a = c.in("Vector");
        boolean scale = operation.equals("Scale");
        String b = scale || c.node().shownInputs().size() < 2 ? null : c.in("Vector 2");
        String factor = scale ? c.in("Scale") : null;
        String value = switch (operation) {
            case "Dot Product" -> "dot(%s, %s)".formatted(a, b);
            case "Distance" -> "distance(%s, %s)".formatted(a, b);
            case "Length" -> "length(" + a + ")";
            default -> null;
        };
        String vector = switch (operation) {
            case "Add" -> "%s + %s".formatted(a, b);
            case "Subtract" -> "%s - %s".formatted(a, b);
            case "Multiply" -> "%s * %s".formatted(a, b);
            case "Divide" -> "nodeDivide(%s, %s)".formatted(a, b);
            case "Cross Product" -> "cross(%s, %s)".formatted(a, b);
            case "Scale" -> "%s * %s".formatted(a, factor);
            case "Normalize" -> "(length(%1$s) > 0.0 ? normalize(%1$s) : vec3(0.0))".formatted(a);
            case "Absolute" -> "abs(" + a + ")";
            case "Minimum" -> "min(%s, %s)".formatted(a, b);
            case "Maximum" -> "max(%s, %s)".formatted(a, b);
            case "Floor" -> "floor(" + a + ")";
            case "Fraction" -> "(%1$s - floor(%1$s))".formatted(a);
            case "Sine" -> "sin(" + a + ")";
            case "Cosine" -> "cos(" + a + ")";
            default -> null;
        };
        c.out("Vector", vector != null ? vector : "vec3(0.0)");
        c.out("Value", value != null ? value : "0.0");
    }
}
