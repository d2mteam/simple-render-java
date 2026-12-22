package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.ShaderNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The graph changes the editor's gestures make, kept free of JavaFX so they can be tested. */
final class GraphEdit {
    /** A graph with new nodes in it, and their ids. */
    record Added(NodeGraph graph, List<Long> ids) {
    }

    private GraphEdit() {
    }

    /** Copies of the nodes with new ids, at the same place, and the links that ran between them. */
    static Added duplicate(NodeGraph graph, Collection<Long> ids) {
        Set<Long> chosen = Set.copyOf(ids);
        Map<Long, Long> newIds = new java.util.HashMap<>();
        long next = graph.nextId();
        NodeGraph result = graph;
        List<Long> added = new ArrayList<>();
        for (ShaderNode node : graph.nodes()) {
            if (chosen.contains(node.id())) {
                newIds.put(node.id(), next);
                result = result.withNode(node.withId(next));
                added.add(next++);
            }
        }
        for (NodeLink link : graph.links()) {
            if (newIds.containsKey(link.fromNode()) && newIds.containsKey(link.toNode())) {
                result = result.withLink(new NodeLink(newIds.get(link.fromNode()), link.fromSocket(),
                        newIds.get(link.toNode()), link.toSocket()));
            }
        }
        return new Added(result, added);
    }

    static Added add(NodeGraph graph, NodeType type, float x, float y) {
        long id = graph.nextId();
        return new Added(graph.withNode(ShaderNode.of(id, type, x, y)), List.of(id));
    }

    /** Links an output to an input, replacing the link that was in the input. Unchanged if not allowed. */
    static NodeGraph link(NodeGraph graph, NodeLink link) {
        return graph.canLink(link) ? graph.withLink(link) : graph;
    }

    /**
     * Takes {@code pulled} off its input and puts it into another input, or just removes it when dropped on
     * nothing ({@code toNode} negative) or on an input that does not accept it.
     */
    static NodeGraph relink(NodeGraph graph, NodeLink pulled, long toNode, String toSocket) {
        NodeGraph without = graph.withoutLink(pulled);
        return link(without, new NodeLink(pulled.fromNode(), pulled.fromSocket(), toNode, toSocket));
    }

    static NodeGraph withoutLinks(NodeGraph graph, Collection<NodeLink> cut) {
        NodeGraph result = graph;
        for (NodeLink link : cut) {
            result = result.withoutLink(link);
        }
        return result;
    }

    /** Puts nodes at new places, by id. */
    static NodeGraph place(NodeGraph graph, Map<Long, float[]> positions) {
        NodeGraph result = graph;
        for (ShaderNode node : graph.nodes()) {
            float[] at = positions.get(node.id());
            if (at != null) {
                result = result.withNode(node.at(at[0], at[1]));
            }
        }
        return result;
    }
}
