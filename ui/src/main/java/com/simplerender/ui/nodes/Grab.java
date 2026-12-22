package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import javafx.geometry.Point2D;

/**
 * Nodes that follow the mouse. Only the views move while it goes on; the graph gets the new places once,
 * when it ends, so one grab is one undo step. Used for dragging nodes, for G, and for new nodes.
 */
final class Grab {
    private final NodeEditor editor;
    private final String undoName;
    private final NodeGraph revertTo;
    private final Map<Long, Point2D> offsets = new HashMap<>();
    private boolean moved;

    /**
     * @param reference the mouse position the nodes keep their distance to
     * @param revertTo  the graph to go back to if the grab is cancelled (new nodes disappear again); {@code null}
     *                  if cancelling just puts the nodes back
     */
    Grab(NodeEditor editor, Collection<Long> ids, Point2D reference, String undoName, NodeGraph revertTo) {
        this.editor = editor;
        this.undoName = undoName;
        this.revertTo = revertTo;
        for (long id : ids) {
            NodeView view = editor.view(id);
            offsets.put(id, new Point2D(view.getLayoutX(), view.getLayoutY()).subtract(reference));
        }
    }

    boolean hasMoved() {
        return moved;
    }

    void moveTo(Point2D mouse) {
        moved = true;
        offsets.forEach((id, offset) -> {
            Point2D at = mouse.add(offset);
            editor.view(id).relocate(at.getX(), at.getY());
        });
        editor.redrawLinks();
    }

    /** Writes the places into the graph and ends the undo step. */
    void confirm() {
        Map<Long, float[]> places = new HashMap<>();
        offsets.keySet().forEach(id -> {
            NodeView view = editor.view(id);
            places.put(id, new float[] { (float) view.getLayoutX(), (float) view.getLayoutY() });
        });
        editor.set(GraphEdit.place(editor.graph(), places));
        editor.commit(undoName);
    }

    void cancel() {
        if (revertTo != null) {
            editor.set(revertTo);
        }
        editor.refresh();
    }
}
