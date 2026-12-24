package com.simplerender.ui.viewport;

import com.simplerender.asset.polygon.MeshSelection.Kind;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;

/** The buttons in a corner of the picture during Edit Mode: what a click selects, and what can be done with it. */
final class EditBar extends CornerBar {
    /** The tools that go on with the mouse, so the view starts them. */
    record Starters(Runnable extrude, Runnable inset, Runnable bevel, Runnable loopCut, Runnable duplicate) {
    }

    private final MeshEditor editor;
    private final Map<Kind, ToggleButton> kinds = new EnumMap<>(Kind.class);
    private final Map<Node, BooleanSupplier> shownWhile = new HashMap<>(); // for what not every shape has
    private final Label selected = new Label();

    /** @param focusView gives the keys back to the view after a click on a button */
    EditBar(MeshEditor editor, Starters starters, Runnable focusView) {
        super(focusView);
        this.editor = editor;
        BooleanSupplier isMesh = () -> !editor.isSpline();
        HBox select = row(only(isMesh, kind(Kind.VERTEX, "Vertices", "1")), only(isMesh, kind(Kind.EDGE, "Edges", "2")),
                only(isMesh, kind(Kind.FACE, "Faces", "3")), selected);
        HBox shape = row(
                button("Extrude", "Pull faces or edges out of a mesh, or make a curve or patch longer (E)",
                        starters.extrude()),
                only(isMesh, button("Inset", "Make smaller faces inside the selected ones (I)", starters.inset())),
                only(isMesh, button("Bevel", "Cut off or round the selected edges (Ctrl+B)", starters.bevel())),
                only(isMesh, button("Loop cut", "Cut new edges around a row of faces, from the selected edge "
                        + "(Ctrl+R: from the edge at the mouse)", starters.loopCut())),
                button("Subdivide", "Cut the selected faces into four, or put new points between the selected ones",
                        editor::subdivide));
        HBox parts = row(
                only(isMesh, button("Duplicate", "Copy the selected faces and move the copy (Shift+D)",
                        starters.duplicate())),
                only(isMesh, button("Merge", "Make one vertex of the selected ones (M)", editor::merge)),
                only(isMesh, button("Fill", "Close a hole with a face, or join faces into one (F)", editor::fill)),
                only(editor::isCurve, button("Close", "Connect both ends of the curve, or take them apart again (F)",
                        editor::fill)),
                button("Delete", "Delete what is selected (X)", editor::delete));
        HBox shading = row(
                only(isMesh, button("Smooth", "Round off the edges in the shading, of the selected or of all faces",
                        () -> editor.shade(true))),
                only(isMesh, button("Flat", "Show the edges in the shading, of the selected or of all faces",
                        () -> editor.shade(false))));
        only(isMesh, shading);
        addRow(select);
        addRow(shape);
        addRow(parts);
        addRow(shading);
        refresh();
    }

    /** Call after anything changed in the editor. */
    void refresh() {
        node().setVisible(editor.isActive());
        if (editor.isActive()) {
            shownWhile.forEach((node, condition) -> show(node, condition.getAsBoolean()));
            kinds.forEach((kind, button) -> button.setSelected(kind == editor.selection().kind()));
            selected.setText(editor.describeSelection());
        }
    }

    private Node only(BooleanSupplier condition, Node node) {
        shownWhile.put(node, condition);
        return node;
    }

    private ToggleButton kind(Kind kind, String text, String key) {
        ToggleButton button = new ToggleButton(text);
        kinds.put(kind, button);
        return prepare(button, "Select " + text.toLowerCase() + " (" + key + ")", () -> {
            editor.selectBy(kind);
            refresh(); // a click on the button that was already down has let it up
        });
    }
}
