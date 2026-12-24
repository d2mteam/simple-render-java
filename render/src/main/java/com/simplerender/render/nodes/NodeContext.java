package com.simplerender.render.nodes;

import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeSocket;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;
import com.simplerender.asset.node.SocketType;
import com.simplerender.render.nodes.GeneratedMaterial.ImageBinding;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What the code of one node can ask for while it is written: the GLSL for its inputs and settings, and a place
 * to declare its outputs. Every output becomes a variable {@code n<id>_<index>} of the type of its socket
 * (float, vec3 for colours and vectors, Surface for shaders).
 */
final class NodeContext {
    private final NodeGraph graph;
    private final ConstantPool constants = new ConstantPool();
    private final StringBuilder body = new StringBuilder();
    private final Set<String> libraries = new LinkedHashSet<>();
    private final List<ImageBinding> images = new ArrayList<>();
    private ShaderNode node;

    NodeContext(NodeGraph graph) {
        this.graph = graph;
    }

    /** Makes {@code node} the one whose code is written. */
    void begin(ShaderNode node) {
        this.node = node;
    }

    ShaderNode node() {
        return node;
    }

    /**
     * The value of an input, converted to the kind of its socket: from its link, else its own value, else the
     * mesh's UVs or the surface normal, else (for a shader) a black surface.
     */
    String in(String input) {
        NodeSocket socket = node.type().input(input);
        Optional<NodeLink> link = graph.linkInto(node.id(), input);
        Optional<ShaderNode> source = link.flatMap(l -> graph.node(l.fromNode()));
        if (source.isPresent() && source.get().type().hasOutput(link.get().fromSocket())) {
            NodeType type = source.get().type();
            String output = link.get().fromSocket();
            return convert(variable(source.get().id(), type, output), type.output(output).type(), socket.type());
        }
        if (socket.type() == SocketType.SHADER) {
            return "blackSurface()";
        }
        if (!socket.hasValue()) {
            return socket.implicit() == NodeSocket.Implicit.NORMAL ? "gNormal" : "vec3(vUv0, 0.0)";
        }
        return value(node.input(input));
    }

    /**
     * As {@link #in}, but a number 0 without a link is written into the text, not kept in a uniform: the compiler
     * then leaves out everything that is multiplied by it.
     */
    String inOrZero(String input) {
        return isZero(input) ? "0.0" : in(input);
    }

    /** Whether the input is the number 0 and has no link. */
    boolean isZero(String input) {
        return graph.linkInto(node.id(), input).isEmpty()
                && node.input(input) instanceof NodeValue.Scalar number && number.value() == 0.0f;
    }

    /** Declares the variable of an output with its value, and returns the variable's name. */
    String out(String output, String expression) {
        NodeSocket socket = node.type().output(output);
        String name = variable(node.id(), node.type(), output);
        line("%s %s = %s;", glslType(socket.type()), name, expression);
        return name;
    }

    /** The name of a variable made for this node that is not an output, e.g. a texture sample both outputs use. */
    String temporary(String suffix) {
        return "n" + node.id() + "_" + suffix;
    }

    void line(String format, Object... arguments) {
        body.append("    ").append(String.format(format, arguments)).append('\n');
    }

    /** A number setting as a float expression. */
    String number(String setting) {
        return constants.scalar(((NodeValue.Scalar) node.setting(setting)).value());
    }

    /** A colour setting as a vec3 expression. */
    String color(String setting) {
        return constants.vec3(((NodeValue.Rgb) node.setting(setting)).color());
    }

    boolean toggle(String setting) {
        return ((NodeValue.Toggle) node.setting(setting)).on();
    }

    /** The position of the chosen option in the setting's list of options. */
    int choiceIndex(String setting) {
        return node.type().setting(setting).options().indexOf(node.choice(setting));
    }

    /** A number kept in the pool, for code that is not an input or a setting (ramp stops). */
    ConstantPool constants() {
        return constants;
    }

    /** Includes a library of {@code shaders/nodes} before the code of the graph. */
    void use(String library) {
        libraries.add(library);
    }

    /**
     * Adds an image to sample.
     *
     * @return the name of its sampler, or {@code null} when there are more images than texture units
     */
    String addImage(TextureData texture, SamplerData sampler) {
        if (images.size() >= GeneratedMaterial.MAX_IMAGES) {
            return null;
        }
        images.add(new ImageBinding(texture, sampler));
        return "uImage" + (images.size() - 1);
    }

    String code() {
        return body.toString();
    }

    Set<String> libraries() {
        return libraries;
    }

    List<ImageBinding> images() {
        return images;
    }

    private String value(NodeValue value) {
        return switch (value) {
            case NodeValue.Scalar scalar -> constants.scalar(scalar.value());
            case NodeValue.Rgb rgb -> constants.vec3(rgb.color());
            case NodeValue.Xyz xyz -> constants.vec3(xyz.vector());
            default -> throw new IllegalStateException("An input cannot hold " + value);
        };
    }

    private static String variable(long node, NodeType type, String output) {
        return "n" + node + "_" + type.outputs().indexOf(type.output(output));
    }

    private static String glslType(SocketType type) {
        return switch (type) {
            case FLOAT -> "float";
            case SHADER -> "Surface";
            default -> "vec3";
        };
    }

    /** The conversions of {@link SocketType}: grey from a number, luminance from a colour, the mean of a vector. */
    private static String convert(String expression, SocketType from, SocketType to) {
        if (from == SocketType.FLOAT && to != SocketType.FLOAT) {
            return "vec3(" + expression + ")";
        }
        if (to == SocketType.FLOAT && from == SocketType.COLOR) {
            return "nodeLuminance(" + expression + ")";
        }
        if (to == SocketType.FLOAT && from == SocketType.VECTOR) {
            return "(dot(" + expression + ", vec3(1.0)) / 3.0)";
        }
        return expression;
    }
}
