package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import java.util.Optional;
import javafx.geometry.Point2D;
import javafx.scene.paint.Color;
import javafx.scene.shape.CubicCurve;

/**
 * Dragging a link: from an output towards an input (a new link), or from a linked input away (the link is pulled
 * off and goes to another input, or disappears when dropped on nothing). Inputs that accept the link light up.
 */
final class LinkDrag {
    private static final double CATCH_DISTANCE = 20;

    private final NodeEditor editor;
    private final NodeLink pulled;          // the link being moved; null for a new one
    private final long fromNode;
    private final String fromSocket;
    private final CubicCurve preview = new CubicCurve();
    private final Point2D start;
    private SocketRow.Socket target;

    /** Starts at an output. */
    LinkDrag(NodeEditor editor, SocketRow.Socket output) {
        this(editor, null, output.node(), output.name());
    }

    /** Starts at a linked input: the link is taken off it. */
    LinkDrag(NodeEditor editor, NodeLink pulled) {
        this(editor, pulled, pulled.fromNode(), pulled.fromSocket());
    }

    private LinkDrag(NodeEditor editor, NodeLink pulled, long fromNode, String fromSocket) {
        this.editor = editor;
        this.pulled = pulled;
        this.fromNode = fromNode;
        this.fromSocket = fromSocket;
        start = editor.view(fromNode).socketPoint(fromSocket, true);
        editor.hideLink(pulled);
        editor.previewLayer().getChildren().add(preview);
        NodeGraph graph = withoutPulled();
        editor.views().forEach(view -> view.highlightInputs(
                name -> graph.canLink(new NodeLink(fromNode, fromSocket, view.id(), name))));
        preview.setFill(null);
        preview.setStroke(Color.web("#e6e6e6"));
        preview.setStrokeWidth(2.2);
        preview.setMouseTransparent(true);
        dragged(start);
    }

    void dragged(Point2D mouse) {
        target = inputNear(mouse).orElse(null);
        Point2D end = target == null ? mouse : editor.view(target.node()).socketPoint(target.name(), false);
        CubicCurve line = LinkLayer.curve(start, end);
        preview.setStartX(line.getStartX());
        preview.setStartY(line.getStartY());
        preview.setControlX1(line.getControlX1());
        preview.setControlY1(line.getControlY1());
        preview.setControlX2(line.getControlX2());
        preview.setControlY2(line.getControlY2());
        preview.setEndX(line.getEndX());
        preview.setEndY(line.getEndY());
    }

    /** Puts the link where it was dropped. */
    void release() {
        NodeGraph graph = editor.graph();
        end();
        if (pulled != null) {
            long node = target == null ? -1 : target.node();
            String socket = target == null ? "" : target.name();
            editor.set(GraphEdit.relink(graph, pulled, node, socket));
            editor.commit(target == null ? "Remove link" : "Move link");
        } else if (target != null) {
            editor.set(GraphEdit.link(graph, new NodeLink(fromNode, fromSocket, target.node(), target.name())));
            editor.commit("Link");
        }
    }

    void cancel() {
        end();
    }

    private void end() {
        editor.previewLayer().getChildren().remove(preview);
        editor.views().forEach(view -> view.highlightInputs(null));
        editor.hideLink(null);
    }

    private NodeGraph withoutPulled() {
        return pulled == null ? editor.graph() : editor.graph().withoutLink(pulled);
    }

    /** The input close to the mouse that accepts the link. */
    private Optional<SocketRow.Socket> inputNear(Point2D mouse) {
        NodeGraph graph = withoutPulled();
        for (NodeView view : editor.views()) {
            for (var socket : editor.graph().node(view.id()).orElseThrow().shownInputs()) {
                boolean close = view.socketPoint(socket.name(), false).distance(mouse) <= CATCH_DISTANCE;
                if (close && graph.canLink(new NodeLink(fromNode, fromSocket, view.id(), socket.name()))) {
                    return Optional.of(new SocketRow.Socket(view.id(), socket.name(), false, socket.type()));
                }
            }
        }
        return Optional.empty();
    }
}
