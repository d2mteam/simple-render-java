package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;

/**
 * The mouse and keys of the node editor, with Blender's keymap: LMB selects, moves and links, MMB pans, the wheel
 * zooms, RMB or Shift+A adds, Ctrl+RMB cuts links, X deletes, Shift+D duplicates, G grabs, Home frames all.
 *
 * <p>One gesture is on at a time, from a press to a release; a {@link Grab} is modal: the nodes follow the mouse
 * until a click. Presses on a control inside a node (a field, a combo box) are left to the control.
 */
final class NodeGestures {
    private static final double DRAG_THRESHOLD = 3;

    /** What a held mouse button is doing. */
    private interface Gesture {
        void dragged(Point2D at, MouseEvent event);

        void released(Point2D at, MouseEvent event);

        default void cancel() {
        }
    }

    private final NodeEditor editor;
    private Gesture gesture;
    private Grab grab;
    private Point2D mouse = Point2D.ZERO;
    private Point2D screen = Point2D.ZERO;
    private Point2D menuPoint = Point2D.ZERO;

    NodeGestures(NodeEditor editor) {
        this.editor = editor;
    }

    void install(Pane view) {
        view.addEventFilter(MouseEvent.MOUSE_PRESSED, this::pressed);
        view.addEventFilter(MouseEvent.MOUSE_DRAGGED, this::dragged);
        view.addEventFilter(MouseEvent.MOUSE_RELEASED, this::released);
        view.addEventFilter(MouseEvent.MOUSE_MOVED, this::moved);
        view.addEventFilter(ScrollEvent.SCROLL, this::scrolled);
    }

    void rememberMenuPoint(Point2D at) {
        menuPoint = at;
    }

    Point2D menuPoint() {
        return menuPoint;
    }

    void grab(Collection<Long> ids, Point2D reference, String undoName,
            NodeGraph revertTo) {
        grab = new Grab(editor, ids, reference, undoName, revertTo);
    }

    // ---- Keys -------------------------------------------------------------------------------

    boolean key(KeyEvent event) {
        if (editor.graph() == null || event.isShortcutDown() || event.isAltDown()) {
            return false;
        }
        KeyCode key = event.getCode();
        if (grab != null && (key == KeyCode.ESCAPE || key == KeyCode.ENTER)) {
            finishGrab(key == KeyCode.ENTER);
            return true;
        }
        if (key == KeyCode.ESCAPE && gesture != null) {
            gesture.cancel();
            gesture = null;
            editor.refresh();
            return true;
        }
        if (event.isShiftDown()) {
            return switch (key) {
                case A -> {
                    editor.showAddMenu(screen, mouse);
                    yield true;
                }
                case D -> {
                    editor.duplicateSelection(mouse);
                    yield true;
                }
                default -> false;
            };
        }
        switch (key) {
            case X, DELETE -> editor.deleteSelection();
            case G -> {
                if (!editor.selection().isEmpty()) {
                    grab(editor.selection(), mouse, "Move nodes", null);
                }
            }
            case HOME -> editor.frameAll();
            case A -> editor.select(editor.graph().nodes().stream().map(node -> node.id()).toList());
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---- Mouse ------------------------------------------------------------------------------

    private void remember(MouseEvent event) {
        mouse = editor.toWorld(event.getSceneX(), event.getSceneY());
        screen = new Point2D(event.getScreenX(), event.getScreenY());
    }

    private void moved(MouseEvent event) {
        remember(event);
        if (grab != null) {
            grab.moveTo(mouse);
        }
    }

    private void pressed(MouseEvent event) {
        remember(event);
        if (editor.graph() == null) {
            return;
        }
        if (grab != null) {
            finishGrab(event.getButton() == MouseButton.PRIMARY);
            event.consume();
            return;
        }
        if (isWidget(event.getTarget()) && event.getButton() != MouseButton.MIDDLE) {
            return;
        }
        editor.focus();
        switch (event.getButton()) {
            case PRIMARY -> gesture = pressedPrimary(event);
            case MIDDLE -> gesture = new Pan(event);
            case SECONDARY -> gesture = event.isShortcutDown() ? new Cut()
                    : onEmptySpace(event) ? new MenuOnRelease() : null;
            default -> { }
        }
        event.consume();
    }

    private Gesture pressedPrimary(MouseEvent event) {
        SocketRow.Socket socket = socketOf(event.getTarget());
        if (socket != null) {
            if (socket.output()) {
                return new Linking(new LinkDrag(editor, socket));
            }
            return editor.graph().linkInto(socket.node(), socket.name())
                    .map(link -> new Linking(new LinkDrag(editor, link))).orElse(null);
        }
        NodeView node = nodeViewOf(event.getTarget());
        if (node == null) {
            Set<Long> base = event.isShiftDown() ? new LinkedHashSet<>(editor.selection()) : Set.of();
            editor.select(List.copyOf(base));
            return new Box(base);
        }
        return pressedNode(node.id(), event.isShiftDown());
    }

    private Gesture pressedNode(long id, boolean shift) {
        List<Long> selected = new ArrayList<>(editor.selection());
        boolean wasSelected = selected.remove(id);
        if (shift && wasSelected) {
            editor.select(selected); // Shift+click on a selected node takes it out
            return null;
        }
        if (!shift && !wasSelected) {
            selected.clear();
        }
        selected.add(id);
        editor.select(selected);
        return new Move(id, shift);
    }

    private void dragged(MouseEvent event) {
        remember(event);
        if (gesture != null) {
            gesture.dragged(mouse, event);
            event.consume();
        }
    }

    private void released(MouseEvent event) {
        remember(event);
        if (gesture != null) {
            Gesture ending = gesture;
            gesture = null;
            ending.released(mouse, event);
            event.consume();
        }
    }

    private void scrolled(ScrollEvent event) {
        if (editor.graph() != null && event.getDeltaY() != 0) {
            editor.zoomAt(event.getSceneX(), event.getSceneY(), event.getDeltaY() > 0 ? 1.1 : 1 / 1.1);
            event.consume();
        }
    }

    private void finishGrab(boolean accept) {
        Grab ending = grab;
        grab = null;
        if (accept) {
            ending.confirm();
        } else {
            ending.cancel();
        }
    }

    // ---- What is under the mouse ------------------------------------------------------------

    private boolean onEmptySpace(MouseEvent event) {
        return socketOf(event.getTarget()) == null && nodeViewOf(event.getTarget()) == null;
    }

    private static SocketRow.Socket socketOf(Object target) {
        return target instanceof Node node && node.getUserData() instanceof SocketRow.Socket socket ? socket : null;
    }

    private static NodeView nodeViewOf(Object target) {
        for (Node node = target instanceof Node n ? n : null; node != null; node = node.getParent()) {
            if (node instanceof NodeView view) {
                return view;
            }
        }
        return null;
    }

    /** A control inside a node (not a plain label) works by itself. */
    private static boolean isWidget(Object target) {
        for (Node node = target instanceof Node n ? n : null; node != null && !(node instanceof NodeView);
                node = node.getParent()) {
            if ((node instanceof Control && !(node instanceof Label)) || node.getStyleClass().contains("node-widget")) {
                return true;
            }
        }
        return false;
    }

    // ---- The gestures -----------------------------------------------------------------------

    /** Dragging selected nodes; a click without a drag on one of several selected nodes keeps just that one. */
    private final class Move implements Gesture {
        private final long clicked;
        private final boolean shift;
        private final Point2D start = mouse;
        private final Grab moving = new Grab(editor, editor.selection(), mouse, "Move nodes", null);

        Move(long clicked, boolean shift) {
            this.clicked = clicked;
            this.shift = shift;
        }

        @Override
        public void dragged(Point2D at, MouseEvent event) {
            if (moving.hasMoved() || at.distance(start) > DRAG_THRESHOLD) {
                moving.moveTo(at);
            }
        }

        @Override
        public void released(Point2D at, MouseEvent event) {
            if (moving.hasMoved()) {
                moving.confirm();
            } else if (!shift) {
                editor.select(List.of(clicked));
            }
        }

        @Override
        public void cancel() {
            moving.cancel();
        }
    }

    /** The rubber band on empty space. */
    private final class Box implements Gesture {
        private final Set<Long> base;
        private final Point2D start = mouse;
        private final Rectangle rectangle = new Rectangle();

        Box(Set<Long> base) {
            this.base = base;
            rectangle.setFill(Color.web("#ffffff", 0.08));
            rectangle.setStroke(Color.web("#e6e6e6"));
            rectangle.getStrokeDashArray().addAll(4.0, 3.0);
            rectangle.setMouseTransparent(true);
            editor.previewLayer().getChildren().add(rectangle);
        }

        @Override
        public void dragged(Point2D at, MouseEvent event) {
            rectangle.setX(Math.min(start.getX(), at.getX()));
            rectangle.setY(Math.min(start.getY(), at.getY()));
            rectangle.setWidth(Math.abs(at.getX() - start.getX()));
            rectangle.setHeight(Math.abs(at.getY() - start.getY()));
            Set<Long> inside = new LinkedHashSet<>(base);
            editor.views().stream().filter(view -> rectangle.getBoundsInParent().intersects(view.getBoundsInParent()))
                    .forEach(view -> inside.add(view.id()));
            editor.select(List.copyOf(inside));
        }

        @Override
        public void released(Point2D at, MouseEvent event) {
            cancel();
        }

        @Override
        public void cancel() {
            editor.previewLayer().getChildren().remove(rectangle);
        }
    }

    private final class Linking implements Gesture {
        private final LinkDrag drag;

        Linking(LinkDrag drag) {
            this.drag = drag;
        }

        @Override
        public void dragged(Point2D at, MouseEvent event) {
            drag.dragged(at);
        }

        @Override
        public void released(Point2D at, MouseEvent event) {
            drag.dragged(at);
            drag.release();
        }

        @Override
        public void cancel() {
            drag.cancel();
        }
    }

    /** Middle mouse button: moves the view. */
    private final class Pan implements Gesture {
        private double x;
        private double y;

        Pan(MouseEvent event) {
            x = event.getSceneX();
            y = event.getSceneY();
        }

        @Override
        public void dragged(Point2D at, MouseEvent event) {
            editor.pan(event.getSceneX() - x, event.getSceneY() - y);
            x = event.getSceneX();
            y = event.getSceneY();
        }

        @Override
        public void released(Point2D at, MouseEvent event) {
        }
    }

    /** Ctrl+RMB: the links the stroke crosses are cut, like Blender's knife. */
    private final class Cut implements Gesture {
        private final Polyline stroke = new Polyline(mouse.getX(), mouse.getY());
        private final Set<NodeLink> cut = new LinkedHashSet<>();
        private Point2D last = mouse;

        Cut() {
            stroke.setStroke(Color.web("#ff5a4a"));
            stroke.setStrokeWidth(1.5);
            stroke.getStrokeDashArray().addAll(5.0, 4.0);
            stroke.setMouseTransparent(true);
            editor.previewLayer().getChildren().add(stroke);
        }

        @Override
        public void dragged(Point2D at, MouseEvent event) {
            stroke.getPoints().addAll(at.getX(), at.getY());
            cut.addAll(editor.linkLayer().crossing(last, at));
            editor.linkLayer().markCut(cut);
            last = at;
        }

        @Override
        public void released(Point2D at, MouseEvent event) {
            cancel();
            if (!cut.isEmpty()) {
                editor.set(GraphEdit.withoutLinks(editor.graph(), cut));
                editor.commit("Cut links");
            }
        }

        @Override
        public void cancel() {
            editor.previewLayer().getChildren().remove(stroke);
            editor.redrawLinks();
        }
    }

    /** RMB on empty space: the add-node menu opens when the button is let go. */
    private final class MenuOnRelease implements Gesture {
        @Override
        public void dragged(Point2D at, MouseEvent event) {
        }

        @Override
        public void released(Point2D at, MouseEvent event) {
            editor.showAddMenu(new Point2D(event.getScreenX(), event.getScreenY()), at);
        }
    }
}
