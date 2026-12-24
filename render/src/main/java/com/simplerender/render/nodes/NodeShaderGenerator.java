package com.simplerender.render.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeSocket;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.ShaderNode;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Turns a node graph into GLSL that stands in for {@code material.glsl}: {@code readSurface()} and
 * {@code discardCutout()} over the same {@code Surface}. Only the nodes that feed the Surface of the Material
 * Output are written, each after the nodes it reads, so the GLSL is a plain list of declarations.
 *
 * <p>The text depends on the structure of the graph (node types, links, choices, whether an image is set, the
 * number of ramp stops) but not on its numbers, which go to a uniform array instead. The only exceptions switch
 * off a costly part of the Principled BSDF when they are 0, see {@link NodeContext#inOrZero}.
 */
public final class NodeShaderGenerator {
    private static final String TAIL = """

            Surface readSurface() {
                Surface s = evalSurface();
                s.opacity = clamp(s.opacity, 0.0, 1.0);
                if (uAlphaMode == 0) {
                    s.opacity = 1.0;
                } else if (uAlphaMode == 1) {
                    if (s.opacity < uAlphaCutoff) {
                        discard;
                    }
                    s.opacity = 1.0;
                }
                return s;
            }

            void discardCutout() {
                if (uAlphaMode == 1 && evalSurface().opacity < uAlphaCutoff) {
                    discard;
                }
            }
            """;

    private final NodeContext context;
    private final NodeGraph graph;
    private final Set<Long> written = new HashSet<>();
    private boolean transmissive;

    private NodeShaderGenerator(NodeGraph graph) {
        this.graph = graph;
        this.context = new NodeContext(graph);
    }

    /** Never fails: an image beyond the texture units reads as a missing one, and an empty graph is black. */
    public static GeneratedMaterial generate(NodeGraph graph) {
        return new NodeShaderGenerator(graph).generate();
    }

    private GeneratedMaterial generate() {
        Optional<ShaderNode> output = graph.output();
        output.ifPresent(this::write);
        String result = "blackSurface()";
        if (output.isPresent()) {
            context.begin(output.get());
            result = context.in("Surface");
        }

        StringBuilder source = new StringBuilder(transmissive ? "#define TRANSMISSION\n" : "");
        source.append("#include \"nodes/common.glsl\"\n");
        context.libraries().forEach(library -> source.append("#include \"").append(library).append("\"\n"));
        if (context.constants().slots() > 0) {
            source.append("uniform vec4 ").append(ConstantPool.UNIFORM).append('[')
                    .append(context.constants().slots()).append("];\n");
        }
        for (int i = 0; i < context.images().size(); i++) {
            source.append("uniform sampler2D uImage").append(i).append(";\n");
        }
        source.append("\nSurface evalSurface() {\n    initGeometry();\n").append(context.code())
                .append("    return ").append(result).append(";\n}\n").append(TAIL);
        return new GeneratedMaterial(source.toString(), context.constants().values(), context.images(),
                transmissive);
    }

    /** Writes the nodes this one reads, then this one. */
    private void write(ShaderNode node) {
        if (!written.add(node.id())) {
            return;
        }
        for (NodeSocket input : node.shownInputs()) {
            graph.linkInto(node.id(), input.name()).flatMap(link -> graph.node(link.fromNode())).ifPresent(this::write);
        }
        context.begin(node);
        transmissive |= node.type() == NodeType.GLASS_BSDF
                || node.type() == NodeType.PRINCIPLED_BSDF && !context.isZero("Transmission");
        switch (node.type().category()) {
            case INPUT -> InputNodes.write(context);
            case SHADER -> ShaderNodes.write(context);
            case TEXTURE -> TextureNodes.write(context);
            case COLOR -> ColorNodes.write(context);
            case VECTOR -> VectorNodes.write(context);
            case CONVERTER -> ConverterNodes.write(context);
            case OUTPUT -> { } // its Surface is the result of the whole graph
        }
    }
}
