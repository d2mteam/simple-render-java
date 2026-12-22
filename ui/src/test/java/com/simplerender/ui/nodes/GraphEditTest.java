package com.simplerender.ui.nodes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.ShaderNode;
import org.junit.jupiter.api.Test;

class GraphEditTest {
    private final NodeGraph graph = NodeGraph.EMPTY
            .withNode(ShaderNode.of(1, NodeType.RGB, 0, 0))
            .withNode(ShaderNode.of(2, NodeType.DIFFUSE_BSDF, 200, 0))
            .withNode(ShaderNode.of(3, NodeType.DIFFUSE_BSDF, 200, 200))
            .withNode(ShaderNode.of(4, NodeType.MATERIAL_OUTPUT, 400, 0))
            .withLink(new NodeLink(1, "Color", 2, "Color"))
            .withLink(new NodeLink(2, "BSDF", 4, "Surface"));

    @Test
    void duplicateKeepsOnlyLinksBetweenTheCopies() {
        GraphEdit.Added copies = GraphEdit.duplicate(graph, java.util.List.of(1L, 2L));

        assertEquals(2, copies.ids().size());
        long rgb = copies.ids().get(0);
        long diffuse = copies.ids().get(1);
        assertEquals(6, copies.graph().nodes().size());
        assertTrue(copies.graph().linkInto(diffuse, "Color").isPresent());
        assertEquals(rgb, copies.graph().linkInto(diffuse, "Color").orElseThrow().fromNode());
        assertEquals(1, copies.graph().linksFrom(2, "BSDF").size(), "the original keeps only its own link");
        assertEquals(3, copies.graph().links().size()); // the two old links and the one between the copies
    }

    @Test
    void pulledLinkMovesToAnotherInputOrDisappears() {
        NodeLink pulled = new NodeLink(1, "Color", 2, "Color");

        NodeGraph moved = GraphEdit.relink(graph, pulled, 3, "Color");
        assertTrue(moved.linkInto(2, "Color").isEmpty());
        assertEquals(1, moved.linkInto(3, "Color").orElseThrow().fromNode());

        NodeGraph removed = GraphEdit.relink(graph, pulled, -1, "");
        assertTrue(removed.linkInto(2, "Color").isEmpty());
        assertEquals(1, removed.links().size());

        NodeGraph refused = GraphEdit.relink(graph, pulled, 3, "Normal.Missing");
        assertEquals(1, refused.links().size());
    }
}
