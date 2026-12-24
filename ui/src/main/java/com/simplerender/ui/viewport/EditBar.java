package com.simplerender.ui.viewport;

import com.simplerender.asset.polygon.MeshSelection.Kind;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javafx.event.Event;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** The buttons in a corner of the picture during Edit Mode: what a click selects, and what can be done with it. */
final class EditBar {
    private final MeshEditor editor;
    private final Runnable focusView;
    private final Map<Kind, ToggleButton> kinds = new EnumMap<>(Kind.class);
    private final Map<Node, BooleanSupplier> shownWhile = new HashMap<>(); // for what not every shape has
    private final Label selected = new Label();
    private final VBox root = new VBox();

    /**
     * @param extrude   these two go on with the mouse, so the view starts them
     * @param focusView gives the keys back to the view after a click on a button
     */
    EditBar(MeshEditor editor, Runnable extrude, Runnable inset, Runnable focusView) {
        this.editor = editor;
        this.focusView = focusView;
        BooleanSupplier isMesh = () -> !editor.isSpline();
        HBox select = row(only(isMesh, kind(Kind.VERTEX, "Vertices", "1")), only(isMesh, kind(Kind.EDGE, "Edges", "2")),
                only(isMesh, kind(Kind.FACE, "Faces", "3")), selected);
        HBox change = row(
                button("Extrude", "Pull faces or edges out of a mesh, or make a curve or patch longer (E)", extrude),
                only(isMesh, button("Inset", "Make smaller faces inside the selected ones (I)", inset)),
                only(isMesh, button("Fill", "Close a hole with a face, or join faces into one (F)", editor::fill)),
                only(editor::isSpline, button("Subdivide", "Put new points between the selected ones",
                        editor::subdivide)),
                only(editor::isCurve, button("Close", "Connect both ends of the curve, or take them apart again (F)",
                        editor::fill)),
                button("Delete", "Delete what is selected (X)", editor::delete),
                only(isMesh, button("Smooth", "Round off the edges in the shading, of the selected or of all faces",
                        () -> editor.shade(true))),
                only(isMesh, button("Flat", "Show the edges in the shading, of the selected or of all faces",
                        () -> editor.shade(false))));
        root.getChildren().addAll(select, change);
        root.getStyleClass().add("edit-bar");
        root.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        // A click between the buttons must not select anything in the picture behind them.
        root.addEventHandler(MouseEvent.MOUSE_PRESSED, Event::consume);
        root.addEventHandler(MouseEvent.MOUSE_DRAGGED, Event::consume);
        root.addEventHandler(MouseEvent.MOUSE_RELEASED, Event::consume);
        refresh();
    }

    Region node() {
        return root;
    }

    /** Call after anything changed in the editor. */
    void refresh() {
        root.setVisible(editor.isActive());
        if (editor.isActive()) {
            shownWhile.forEach((node, condition) -> {
                node.setVisible(condition.getAsBoolean());
                node.setManaged(condition.getAsBoolean());
            });
            kinds.forEach((kind, button) -> button.setSelected(kind == editor.selection().kind()));
            selected.setText(editor.describeSelection());
        }
    }

    private static HBox row(Node... nodes) {
        HBox row = new HBox(3, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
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

    private Button button(String text, String help, Runnable action) {
        return prepare(new Button(text), help, action);
    }

    private <T extends ButtonBase> T prepare(T button, String help, Runnable action) {
        button.setTooltip(new Tooltip(help));
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> {
            focusView.run();
            action.run();
        });
        return button;
    }
}
