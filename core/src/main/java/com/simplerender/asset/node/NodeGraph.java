package com.simplerender.asset.node;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The nodes of a material and the links between them, like a material's node tree in Blender. Immutable:
 * every change makes a new graph, so undo keeps old graphs and the renderer can read one from another thread.
 *
 * <p>Every input takes at most one link; an output may feed many inputs. Links never form a loop and never
 * join a shader socket with any other kind (see {@link SocketType#canLinkTo}). The material looks like what
 * is linked into the Surface of its first Material Output node.
 */
public record NodeGraph(List<ShaderNode> nodes, List<NodeLink> links) {
    public static final NodeGraph EMPTY = new NodeGraph(List.of(), List.of());

    public NodeGraph {
        nodes = List.copyOf(nodes);
        links = List.copyOf(links);
    }

    public Optional<ShaderNode> node(long id) {
        return nodes.stream().filter(node -> node.id() == id).findFirst();
    }

    /** The first Material Output node: the one that decides what the material looks like. */
    public Optional<ShaderNode> output() {
        return nodes.stream().filter(node -> node.type() == NodeType.MATERIAL_OUTPUT).findFirst();
    }

    /** The link into an input, if it has one. */
    public Optional<NodeLink> linkInto(long node, String input) {
        return links.stream().filter(link -> link.toNode() == node && link.toSocket().equals(input)).findFirst();
    }

    /** The links out of one output. */
    public List<NodeLink> linksFrom(long node, String output) {
        return links.stream().filter(link -> link.fromNode() == node && link.fromSocket().equals(output)).toList();
    }

    /** An id that no node of this graph has yet. */
    public long nextId() {
        return nodes.stream().mapToLong(ShaderNode::id).max().orElse(0) + 1;
    }

    /** Adds the node, or replaces the node with the same id. */
    public NodeGraph withNode(ShaderNode node) {
        List<ShaderNode> changed = new ArrayList<>(nodes);
        int index = indexOf(node.id());
        if (index >= 0) {
            changed.set(index, node);
        } else {
            changed.add(node);
        }
        return new NodeGraph(changed, links);
    }

    /** Removes the nodes and every link to or from them. */
    public NodeGraph withoutNodes(Collection<Long> ids) {
        Set<Long> gone = Set.copyOf(ids);
        return new NodeGraph(nodes.stream().filter(node -> !gone.contains(node.id())).toList(),
                links.stream().filter(link -> !gone.contains(link.fromNode()) && !gone.contains(link.toNode())).toList());
    }

    /**
     * Whether {@link #withLink} accepts the link: both sockets exist, it goes from an output to an input of
     * another node, the socket types fit, and it does not close a loop.
     */
    public boolean canLink(NodeLink link) {
        Optional<ShaderNode> from = node(link.fromNode());
        Optional<ShaderNode> to = node(link.toNode());
        if (from.isEmpty() || to.isEmpty() || link.fromNode() == link.toNode()
                || !from.get().type().hasOutput(link.fromSocket()) || !to.get().type().hasInput(link.toSocket())) {
            return false;
        }
        SocketType out = from.get().type().output(link.fromSocket()).type();
        SocketType in = to.get().type().input(link.toSocket()).type();
        return out.canLinkTo(in) && !feeds(link.toNode(), link.fromNode());
    }

    /** Adds the link, replacing the one that went into the same input before. Throws if {@link #canLink} is false. */
    public NodeGraph withLink(NodeLink link) {
        if (!canLink(link)) {
            throw new IllegalArgumentException("Cannot link " + link);
        }
        List<NodeLink> changed = new ArrayList<>(withoutLinkInto(link.toNode(), link.toSocket()).links);
        changed.add(link);
        return new NodeGraph(nodes, changed);
    }

    public NodeGraph withoutLink(NodeLink link) {
        return new NodeGraph(nodes, links.stream().filter(existing -> !existing.equals(link)).toList());
    }

    public NodeGraph withoutLinkInto(long node, String input) {
        return new NodeGraph(nodes,
                links.stream().filter(link -> link.toNode() != node || !link.toSocket().equals(input)).toList());
    }

    /** Whether something flows from node {@code from} to node {@code to} along the links. */
    private boolean feeds(long from, long to) {
        Set<Long> seen = new HashSet<>();
        Deque<Long> next = new ArrayDeque<>(List.of(from));
        while (!next.isEmpty()) {
            long current = next.pop();
            if (current == to) {
                return true;
            }
            if (seen.add(current)) {
                links.stream().filter(link -> link.fromNode() == current).forEach(link -> next.push(link.toNode()));
            }
        }
        return false;
    }

    private int indexOf(long id) {
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).id() == id) {
                return i;
            }
        }
        return -1;
    }
}
