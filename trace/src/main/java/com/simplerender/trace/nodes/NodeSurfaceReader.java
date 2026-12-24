package com.simplerender.trace.nodes;

import com.simplerender.asset.TextureData;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.trace.Image;
import com.simplerender.trace.Surface;
import com.simplerender.trace.SurfacePoint;
import com.simplerender.trace.SurfaceReader;
import java.util.function.Function;

/**
 * A material with a node graph. It gives the values of the GLSL that the renderer makes of the same graph; the graph
 * is turned into a {@link Program} once, here.
 */
public final class NodeSurfaceReader implements SurfaceReader {
    private final Program program;
    private final boolean needsNeighbours;

    /** @param images gives the pixels of a texture; the same ones each time */
    public NodeSurfaceReader(NodeGraph graph, Function<TextureData, Image> images) {
        NodeCompiler compiler = new NodeCompiler(graph, images);
        program = compiler.material();
        needsNeighbours = compiler.needsNeighbours();
    }

    @Override
    public Surface read(SurfacePoint point) {
        Surface surface = program.run(point).surface(program.result());
        surface.opacity = GlslMath.clamp(surface.opacity, 0.0f, 1.0f);
        return surface;
    }

    @Override
    public boolean needsNeighbours() {
        return needsNeighbours;
    }
}
