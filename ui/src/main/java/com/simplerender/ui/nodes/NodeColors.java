package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeCategory;
import com.simplerender.asset.node.SocketType;
import javafx.scene.paint.Color;

/** The colours of the node editor: node headers by category and sockets by type, as in Blender. */
final class NodeColors {
    private NodeColors() {
    }

    static Color header(NodeCategory category) {
        return switch (category) {
            case INPUT -> Color.web("#a13a47");
            case OUTPUT -> Color.web("#8f3a3a");
            case SHADER -> Color.web("#2f9a5a");
            case TEXTURE -> Color.web("#c07a2c");
            case COLOR -> Color.web("#a8a232");
            case VECTOR -> Color.web("#5252b8");
            case CONVERTER -> Color.web("#2b8a9a");
        };
    }

    static Color socket(SocketType type) {
        return switch (type) {
            case FLOAT -> Color.web("#a1a1a1");
            case COLOR -> Color.web("#c7c729");
            case VECTOR -> Color.web("#6363c7");
            case SHADER -> Color.web("#63c763");
        };
    }

    static String css(Color color) {
        return String.format("#%02x%02x%02x", Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255));
    }
}
