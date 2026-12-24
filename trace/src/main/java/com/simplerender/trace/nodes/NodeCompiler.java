package com.simplerender.trace.nodes;

import com.simplerender.asset.TextureData;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeSocket;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;
import com.simplerender.asset.node.SocketType;
import com.simplerender.math.Vector3f;
import com.simplerender.trace.Image;
import com.simplerender.trace.Surface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * Makes a {@link Program} of a node graph, like {@code NodeShaderGenerator} makes GLSL: a node asks here for the
 * registers of its inputs and settings and of its outputs, and adds its steps. Only nodes that are asked for get
 * compiled, each once. Used for one program.
 */
final class NodeCompiler {
    /** An output of a node. */
    private record Output(long node, String socket) {
    }

    private final NodeGraph graph;
    private final Function<TextureData, Image> images;
    private final List<Step> steps = new ArrayList<>();
    private final Map<Output, Integer> outputs = new HashMap<>();
    private float[] initial = new float[32];
    private int used;
    private int surfaces;
    private int uv = -1;
    private int normal = -1;
    private int blackSurface = -1;
    private boolean needsNeighbours;
    private ShaderNode node;

    NodeCompiler(NodeGraph graph, Function<TextureData, Image> images) {
        this.graph = graph;
        this.images = images;
    }

    /** The program whose result is the surface of the graph's Material Output. */
    Program material() {
        Optional<ShaderNode> output = graph.output();
        int result;
        if (output.isPresent()) {
            node = output.get();
            result = in("Surface");
        } else {
            result = blackSurface();
        }
        return program(result);
    }

    ShaderNode node() {
        return node;
    }

    /**
     * The register of an input, converted to the kind of its socket: from its link, else its own value, else the
     * mesh's UVs or the surface normal, else (for a shader) a black surface.
     */
    int in(String input) {
        NodeSocket socket = node.type().input(input);
        Optional<NodeLink> link = graph.linkInto(node.id(), input);
        Optional<ShaderNode> source = link.flatMap(l -> graph.node(l.fromNode()));
        if (source.isPresent() && source.get().type().hasOutput(link.get().fromSocket())) {
            String name = link.get().fromSocket();
            SocketType from = source.get().type().output(name).type();
            return convert(compile(source.get(), name), from, socket.type());
        }
        if (socket.type() == SocketType.SHADER) {
            return blackSurface();
        }
        if (!socket.hasValue()) {
            return socket.implicit() == NodeSocket.Implicit.NORMAL ? normal() : uv();
        }
        return switch (node.input(input)) {
            case NodeValue.Scalar scalar -> constant(scalar.value());
            case NodeValue.Rgb rgb -> constant(rgb.color());
            case NodeValue.Xyz xyz -> constant(xyz.vector());
            default -> throw new IllegalStateException("An input cannot hold " + node.input(input));
        };
    }

    /** The register of an output of the current node, for its step to write. */
    int out(String output) {
        SocketType type = node.type().output(output).type();
        int slot = type == SocketType.SHADER ? surfaces++ : allocate(type == SocketType.FLOAT ? 1 : 3);
        outputs.put(new Output(node.id(), output), slot);
        return slot;
    }

    void step(Step step) {
        steps.add(step);
    }

    /** Whether the input has no link: it keeps one value for every point. */
    boolean isUnlinked(String input) {
        return graph.linkInto(node.id(), input).isEmpty();
    }

    /** Whether anything reads this output, so that costly outputs nobody looks at can be left out. */
    boolean isRead(String output) {
        return !graph.linksFrom(node.id(), output).isEmpty();
    }

    /** A number setting. */
    float number(String setting) {
        return ((NodeValue.Scalar) node.setting(setting)).value();
    }

    /** A colour setting. */
    Vector3f color(String setting) {
        return ((NodeValue.Rgb) node.setting(setting)).color();
    }

    boolean toggle(String setting) {
        return ((NodeValue.Toggle) node.setting(setting)).on();
    }

    /** The position of the chosen option in the setting's list of options. */
    int choiceIndex(String setting) {
        return node.type().setting(setting).options().indexOf(node.choice(setting));
    }

    Image image(TextureData texture) {
        return images.apply(texture);
    }

    /** A program of its own for the current node, for reading inputs at other points than the current one. */
    Program separateProgram(ToIntFunction<NodeCompiler> result) {
        NodeCompiler compiler = new NodeCompiler(graph, images);
        compiler.node = node;
        int slot = result.applyAsInt(compiler);
        return compiler.program(slot);
    }

    /** A register for a number that is not an output. */
    int temporary() {
        return allocate(1);
    }

    /** Says that a step looks at the neighbouring points. */
    void useNeighbours() {
        needsNeighbours = true;
    }

    boolean needsNeighbours() {
        return needsNeighbours;
    }

    private Program program(int result) {
        return new Program(steps.toArray(Step[]::new), Arrays.copyOf(initial, used), surfaces, result);
    }

    private int compile(ShaderNode source, String output) {
        Output wanted = new Output(source.id(), output);
        if (!outputs.containsKey(wanted)) {
            ShaderNode reader = node;
            node = source;
            switch (source.type().category()) {
                case INPUT -> InputNodes.compile(this);
                case SHADER -> ShaderNodes.compile(this);
                case TEXTURE -> TextureNodes.compile(this);
                case COLOR -> ColorNodes.compile(this);
                case VECTOR -> VectorNodes.compile(this);
                case CONVERTER -> ConverterNodes.compile(this);
                case OUTPUT -> throw new IllegalStateException("The output node feeds nothing");
            }
            node = reader;
        }
        return outputs.get(wanted);
    }

    /** The conversions of {@link SocketType}: grey from a number, luminance from a colour, the mean of a vector. */
    private int convert(int from, SocketType type, SocketType to) {
        if (type == SocketType.FLOAT && to != SocketType.FLOAT) {
            int slot = allocate(3);
            step((p, r) -> r.set(slot, r.get(from), r.get(from), r.get(from)));
            return slot;
        }
        if (to == SocketType.FLOAT && type == SocketType.COLOR) {
            int slot = allocate(1);
            step((p, r) -> r.set(slot, ColorMath.luminance(r.get(from), r.get(from + 1), r.get(from + 2))));
            return slot;
        }
        if (to == SocketType.FLOAT && type == SocketType.VECTOR) {
            int slot = allocate(1);
            step((p, r) -> r.set(slot, (r.get(from) + r.get(from + 1) + r.get(from + 2)) / 3.0f));
            return slot;
        }
        return from;
    }

    private int allocate(int size) {
        if (used + size > initial.length) {
            initial = Arrays.copyOf(initial, initial.length * 2);
        }
        used += size;
        return used - size;
    }

    private int constant(float value) {
        int slot = allocate(1);
        initial[slot] = value;
        return slot;
    }

    private int constant(Vector3f value) {
        int slot = allocate(3);
        initial[slot] = value.x();
        initial[slot + 1] = value.y();
        initial[slot + 2] = value.z();
        return slot;
    }

    /** (u, v, 0) of UV set 0. */
    private int uv() {
        if (uv < 0) {
            int slot = allocate(3);
            step((p, r) -> r.set(slot, p.u0(), p.v0(), 0.0f));
            uv = slot;
        }
        return uv;
    }

    /** The normal of the mesh on the side that is seen. */
    private int normal() {
        if (normal < 0) {
            int slot = allocate(3);
            step((p, r) -> r.set(slot, p.faceNormal()));
            normal = slot;
        }
        return normal;
    }

    private int blackSurface() {
        if (blackSurface < 0) {
            int slot = surfaces++;
            step((p, r) -> {
                r.surfaces()[slot] = new Surface(p);
            });
            blackSurface = slot;
        }
        return blackSurface;
    }
}
