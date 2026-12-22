package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.ShaderNode;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Affine;
import javafx.stage.Window;

/**
 * The node editor, like Blender's Shader Editor: shows and edits the node graph of the active mesh's material.
 *
 * <p>The views are kept and updated in place when the document changes, so dragging a slider or a node never
 * rebuilds what is under the mouse. The mouse and keys are in {@link NodeGestures}.
 */
public final class NodeEditor implements NodeHost {
    private static final double MIN_ZOOM = 0.25;
    private static final double MAX_ZOOM = 2.0;

    private final MaterialGraph model;
    private final Executor executor;
    private final StatusBar status;
    private final StackPane root = new StackPane();
    private final Pane view = new Pane();
    private final GridCanvas grid = new GridCanvas();
    private final Group world = new Group();
    private final LinkLayer links = new LinkLayer();
    private final Group nodeLayer = new Group();
    private final Group preview = new Group();
    private final Affine transform = new Affine();
    private final Map<Long, NodeView> views = new HashMap<>();
    private final Set<Long> selection = new LinkedHashSet<>(); // the last one is the active node
    private final Label hintText = new Label();
    private final Button useNodes = new Button("Use Nodes");
    private final VBox hint = new VBox(10, hintText, useNodes);
    private final NodeGestures gestures;
    private final AddNodeMenu addMenu;
    private double panX = 40;
    private double panY = 40;
    private double zoom = 1;
    private NodeLink hiddenLink;
    private long shownObject = -1;
    private boolean framePending;
    private boolean linksStale;

    public NodeEditor(Document document, Executor executor, StatusBar status) {
        this.model = new MaterialGraph(document);
        this.executor = executor;
        this.status = status;
        root.getStyleClass().add("node-editor");
        root.setMinSize(0, 0);
        root.setFocusTraversable(true);
        world.getChildren().addAll(links, nodeLayer, preview);
        world.getTransforms().add(transform);
        view.getChildren().addAll(grid, world);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(view.widthProperty());
        clip.heightProperty().bind(view.heightProperty());
        view.setClip(clip);
        grid.widthProperty().addListener(observable -> frameWhenSized());
        grid.heightProperty().addListener(observable -> frameWhenSized());
        // The canvas is not laid out by a Pane: it follows the pane's size by hand.
        view.widthProperty().addListener((observable, old, width) ->
                grid.resize(width.doubleValue(), view.getHeight()));
        view.heightProperty().addListener((observable, old, height) ->
                grid.resize(view.getWidth(), height.doubleValue()));

        hintText.getStyleClass().add("hint");
        useNodes.setOnAction(event -> model.useNodes());
        hint.setAlignment(Pos.CENTER);
        hint.setPickOnBounds(false);
        root.getChildren().addAll(view, hint);

        addMenu = new AddNodeMenu(this::addNode);
        gestures = new NodeGestures(this);
        gestures.install(view);
        new ImageDrop(this, root);
        root.sceneProperty().addListener((observable, old, scene) -> {
            nodeLayer.getChildren().clear();
            views.clear();
            shownObject = -1;
            refresh();
        });
        document.addListener(this::refresh);
        showView();
        refresh();
    }

    public Node node() {
        return root;
    }

    /** Whether the editor's keys apply: it has the focus, or the mouse is over it. */
    public boolean isActive() {
        return root.isHover() || root.isFocusWithin();
    }

    /** Handles a key press if the editor knows it; {@code true} means the key is used. */
    public boolean key(javafx.scene.input.KeyEvent event) {
        return gestures.key(event);
    }

    // ---- NodeHost ---------------------------------------------------------------------------

    @Override
    public ShaderNode node(long id) {
        NodeGraph graph = model.graph();
        return graph == null ? null : graph.node(id).orElse(null);
    }

    @Override
    public void edit(ShaderNode edited) {
        model.set(model.graph().withNode(edited));
    }

    @Override
    public void commit(String name) {
        model.commit(name);
    }

    /** Real layout can differ from the one done in {@link NodeView#update}; the links follow it once it is done. */
    @Override
    public void laidOut() {
        if (!linksStale) {
            linksStale = true;
            Platform.runLater(() -> {
                linksStale = false;
                redrawLinks();
            });
        }
    }

    @Override
    public Executor executor() {
        return executor;
    }

    @Override
    public StatusBar status() {
        return status;
    }

    // ---- What the gestures use --------------------------------------------------------------

    NodeGraph graph() {
        return model.graph();
    }

    void set(NodeGraph graph) {
        model.set(graph);
    }

    NodeView view(long id) {
        return views.get(id);
    }

    Collection<NodeView> views() {
        return views.values();
    }

    Group previewLayer() {
        return preview;
    }

    Window window() {
        return root.getScene().getWindow();
    }

    StatusBar statusBar() {
        return status;
    }

    Pane eventView() {
        return view;
    }

    Point2D toWorld(double sceneX, double sceneY) {
        return world.sceneToLocal(sceneX, sceneY);
    }

    Set<Long> selection() {
        return selection;
    }

    long active() {
        return selection.isEmpty() ? -1 : selection.stream().reduce((first, second) -> second).orElse(-1L);
    }

    /** Selects these nodes; the last one becomes the active one and comes to the front. */
    void select(Collection<Long> ids) {
        selection.clear();
        selection.addAll(ids);
        styleSelection();
        redrawLinks();
        selection.stream().reduce((first, second) -> second).map(views::get).ifPresent(NodeView::toFront);
    }

    /** Draws a link as hidden because a preview of it is being dragged; {@code null} shows all again. */
    void hideLink(NodeLink link) {
        hiddenLink = link;
        redrawLinks();
    }

    void redrawLinks() {
        NodeGraph graph = model.graph();
        if (graph != null) {
            links.draw(graph, views::get, hiddenLink, selection);
        }
    }

    LinkLayer linkLayer() {
        return links;
    }

    // ---- Showing the graph ------------------------------------------------------------------

    /** Reads the document again: updates what changed and leaves the rest alone. */
    void refresh() {
        NodeGraph graph = model.graph();
        if (root.getScene() == null) {
            return; // not shown: the sceneProperty listener builds everything when it is
        }
        hint.setVisible(graph == null);
        view.setVisible(graph != null);
        if (graph == null) {
            hintText.setText(model.mesh().isPresent() ? "This material has no nodes."
                    : "Select a mesh object to edit its material nodes.");
            useNodes.setVisible(model.mesh().isPresent());
            useNodes.setManaged(model.mesh().isPresent());
            shownObject = -1;
            return;
        }
        long object = model.mesh().map(SceneObject::id).orElse(-1L);
        if (object != shownObject) {
            shownObject = object;
            selection.clear();
            framePending = true;
        }
        for (ShaderNode node : graph.nodes()) {
            NodeView nodeView = views.get(node.id());
            if (nodeView == null) {
                nodeView = new NodeView(node, this);
                views.put(node.id(), nodeView);
                nodeLayer.getChildren().add(nodeView);
            }
            nodeView.relocate(node.x(), node.y());
            nodeView.update(node, graph);
        }
        views.entrySet().removeIf(entry -> {
            boolean gone = graph.node(entry.getKey()).isEmpty();
            if (gone) {
                nodeLayer.getChildren().remove(entry.getValue());
            }
            return gone;
        });
        selection.removeIf(id -> !views.containsKey(id));
        styleSelection();
        redrawLinks();
        frameWhenSized();
    }

    private void styleSelection() {
        long active = active();
        views.forEach((id, nodeView) -> nodeView.setSelected(selection.contains(id), id == active));
    }

    // ---- The view: pan, zoom, frame ---------------------------------------------------------

    private void showView() {
        transform.setToTransform(zoom, 0, panX, 0, zoom, panY);
        grid.show(panX, panY, zoom);
    }

    void pan(double dx, double dy) {
        panX += dx;
        panY += dy;
        showView();
    }

    /** Zooms by a factor, keeping the point under the mouse where it is. */
    void zoomAt(double sceneX, double sceneY, double factor) {
        Point2D before = toWorld(sceneX, sceneY);
        zoom = Math.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        showView();
        Point2D after = toWorld(sceneX, sceneY);
        panX += (after.getX() - before.getX()) * zoom;
        panY += (after.getY() - before.getY()) * zoom;
        showView();
    }

    /** Fits all nodes into the view (Home). */
    void frameAll() {
        framePending = true;
        frameWhenSized();
    }

    private void frameWhenSized() {
        if (!framePending || view.getWidth() < 50 || view.getHeight() < 50 || views.isEmpty()) {
            return;
        }
        framePending = false;
        // Views made in this pulse have no size yet: style and lay them out before measuring.
        nodeLayer.applyCss();
        nodeLayer.layout();
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (NodeView nodeView : views.values()) {
            minX = Math.min(minX, nodeView.getLayoutX());
            minY = Math.min(minY, nodeView.getLayoutY());
            maxX = Math.max(maxX, nodeView.getLayoutX() + nodeView.getWidth());
            maxY = Math.max(maxY, nodeView.getLayoutY() + nodeView.getHeight());
        }
        double margin = 40;
        zoom = Math.clamp(Math.min((view.getWidth() - 2 * margin) / (maxX - minX),
                (view.getHeight() - 2 * margin) / (maxY - minY)), MIN_ZOOM, 1.0);
        panX = (view.getWidth() - (maxX - minX) * zoom) / 2 - minX * zoom;
        panY = (view.getHeight() - (maxY - minY) * zoom) / 2 - minY * zoom;
        showView();
    }

    // ---- Adding nodes -----------------------------------------------------------------------

    void focus() {
        root.requestFocus();
    }

    void showAddMenu(Point2D screen, Point2D at) {
        if (model.graph() != null) {
            addMenu.show(window(), screen.getX(), screen.getY());
            gestures.rememberMenuPoint(at);
        }
    }

    /** A new node from the add menu: it follows the mouse until a click. */
    private void addNode(NodeType type) {
        Point2D at = gestures.menuPoint();
        NodeGraph before = model.graph();
        GraphEdit.Added added = GraphEdit.add(before, type, (float) (at.getX() - type.width() / 2.0),
                (float) at.getY() - 10);
        set(added.graph());
        select(added.ids());
        gestures.grab(added.ids(), at, "Add node", before);
    }

    /** Copies of the selected nodes, which follow the mouse until a click. */
    void duplicateSelection(Point2D mouse) {
        NodeGraph before = model.graph();
        GraphEdit.Added copies = GraphEdit.duplicate(before, selection);
        if (!copies.ids().isEmpty()) {
            set(copies.graph());
            select(copies.ids());
            gestures.grab(copies.ids(), mouse, "Duplicate nodes", before);
        }
    }

    void deleteSelection() {
        if (!selection.isEmpty()) {
            set(model.graph().withoutNodes(selection));
            commit("Delete nodes");
        }
    }
}
