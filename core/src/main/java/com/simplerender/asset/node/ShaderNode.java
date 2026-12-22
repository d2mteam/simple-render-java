package com.simplerender.asset.node;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One node of a {@link NodeGraph}. Immutable; the {@code with...} methods make changed copies.
 *
 * @param id       unique within its graph
 * @param x        left edge in the editor, in pixels at 100 % zoom; y grows downwards
 * @param y        top edge in the editor
 * @param inputs   values of inputs that differ from their default, by input name; a linked input ignores its value
 * @param settings values of settings that differ from their default, by setting name
 */
public record ShaderNode(long id, NodeType type, float x, float y, Map<String, NodeValue> inputs,
        Map<String, NodeValue> settings) {

    private static final Set<String> ONE_VALUE_MATH = Set.of("Square Root", "Absolute", "Sign", "Round", "Floor", "Ceil",
            "Fraction", "Sine", "Cosine", "Tangent");
    private static final Set<String> ONE_VECTOR_MATH = Set.of("Normalize", "Length", "Absolute", "Floor", "Fraction",
            "Sine", "Cosine");
    private static final Set<String> VALUE_VECTOR_MATH = Set.of("Dot Product", "Distance", "Length");

    public ShaderNode {
        inputs.forEach((name, value) -> {
            NodeSocket socket = type.input(name);
            if (!socket.hasValue() || socket.defaultValue().getClass() != value.getClass()) {
                throw new IllegalArgumentException(type.label() + "." + name + " cannot hold " + value);
            }
        });
        settings.forEach((name, value) -> {
            NodeSetting setting = type.setting(name);
            boolean fits = setting.defaultValue().getClass() == value.getClass()
                    && (!(value instanceof NodeValue.Choice choice) || setting.options().contains(choice.option()));
            if (!fits) {
                throw new IllegalArgumentException(type.label() + "." + name + " cannot hold " + value);
            }
        });
        inputs = Map.copyOf(inputs);
        settings = Map.copyOf(settings);
    }

    /** A node with every value at its default. */
    public static ShaderNode of(long id, NodeType type, float x, float y) {
        return new ShaderNode(id, type, x, y, Map.of(), Map.of());
    }

    /** The value of an input (its default unless changed); {@code null} for shader and implicit inputs. */
    public NodeValue input(String name) {
        NodeValue value = inputs.get(name);
        return value != null ? value : type.input(name).defaultValue();
    }

    /** The value of a setting (its default unless changed). */
    public NodeValue setting(String name) {
        NodeValue value = settings.get(name);
        return value != null ? value : type.setting(name).defaultValue();
    }

    /** The chosen option of a choice setting, e.g. {@code node.choice("Operation")}. */
    public String choice(String setting) {
        return ((NodeValue.Choice) setting(setting)).option();
    }

    public ShaderNode withInput(String name, NodeValue value) {
        Map<String, NodeValue> changed = new HashMap<>(inputs);
        changed.put(name, value);
        return new ShaderNode(id, type, x, y, changed, settings);
    }

    public ShaderNode withSetting(String name, NodeValue value) {
        Map<String, NodeValue> changed = new HashMap<>(settings);
        changed.put(name, value);
        return new ShaderNode(id, type, x, y, inputs, changed);
    }

    public ShaderNode at(float x, float y) {
        return new ShaderNode(id, type, x, y, inputs, settings);
    }

    public ShaderNode withId(long id) {
        return new ShaderNode(id, type, x, y, inputs, settings);
    }

    /**
     * The inputs the node uses with its current settings, as Blender shows them: Math and Vector Math hide the
     * operands their operation does not read, and Mapping hides Location for the Vector and Normal types. The
     * renderer reads only these; the editor shows only these.
     */
    public List<NodeSocket> shownInputs() {
        return switch (type) {
            case MATH -> {
                String operation = choice("Operation");
                int count = ONE_VALUE_MATH.contains(operation) ? 1 : operation.equals("Multiply Add") ? 3 : 2;
                yield type.inputs().subList(0, count);
            }
            case VECTOR_MATH -> {
                String operation = choice("Operation");
                if (ONE_VECTOR_MATH.contains(operation)) {
                    yield List.of(type.input("Vector"));
                }
                yield operation.equals("Scale") ? List.of(type.input("Vector"), type.input("Scale"))
                        : List.of(type.input("Vector"), type.input("Vector 2"));
            }
            case MAPPING -> {
                String kind = choice("Type");
                yield kind.equals("Vector") || kind.equals("Normal")
                        ? type.inputs().stream().filter(socket -> !socket.name().equals("Location")).toList()
                        : type.inputs();
            }
            default -> type.inputs();
        };
    }

    /** The outputs that give something with the current settings: Vector Math gives either Vector or Value. */
    public List<NodeSocket> shownOutputs() {
        if (type == NodeType.VECTOR_MATH) {
            return List.of(type.output(VALUE_VECTOR_MATH.contains(choice("Operation")) ? "Value" : "Vector"));
        }
        return type.outputs();
    }
}
