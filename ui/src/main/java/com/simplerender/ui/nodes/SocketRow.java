package com.simplerender.ui.nodes;

import com.simplerender.asset.node.SocketType;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/** One line of a node with a socket circle on its left edge (an input) or right edge (an output). */
final class SocketRow extends HBox {
    /** Which socket a circle belongs to; it is the circle's user data, so that a mouse hit can be traced back. */
    record Socket(long node, String name, boolean output, SocketType type) {
    }

    private static final double RADIUS = 6;

    private final Socket socket;
    private final Circle circle = new Circle(RADIUS);

    SocketRow(Socket socket, Node... content) {
        super(4, content);
        this.socket = socket;
        getStyleClass().add("socket-row");
        setAlignment(socket.output() ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        for (Node child : content) {
            if (!socket.output() && !(child instanceof Label)) {
                HBox.setHgrow(child, Priority.ALWAYS); // a bar or a "name  field" fills the row
            }
        }
        circle.setFill(NodeColors.socket(socket.type()));
        circle.setStroke(Color.web("#121212"));
        circle.setUserData(socket);
        circle.setManaged(false);
        getChildren().add(circle);
    }

    Socket socket() {
        return socket;
    }

    /** Lights up the circle while a link is dragged that this input would accept. */
    void highlight(boolean on) {
        circle.setStroke(on ? Color.WHITE : Color.web("#121212"));
        circle.setStrokeWidth(on ? 2.5 : 1);
        circle.setRadius(on ? RADIUS + 1.5 : RADIUS);
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        circle.setCenterX(socket.output() ? getWidth() : 0);
        circle.setCenterY(getHeight() / 2);
    }
}
