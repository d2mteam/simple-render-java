package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeSetting;
import com.simplerender.asset.node.NodeSocket;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * One node as a box: a coloured header, then the outputs, the settings and the inputs, as in Blender.
 * The settings are made once; the sockets are made again only when the shown sockets or their links change,
 * so a slider that is being dragged is never replaced under the mouse.
 */
final class NodeView extends VBox {
    private final long id;
    private final NodeType type;
    private final NodeHost host;
    private final VBox outputs = new VBox();
    private final VBox settings = new VBox();
    private final VBox inputs = new VBox();
    private final Map<String, SocketRow> outputRows = new HashMap<>();
    private final Map<String, SocketRow> inputRows = new HashMap<>();
    private final List<Runnable> settingRefreshers = new ArrayList<>();
    private final List<Runnable> inputRefreshers = new ArrayList<>();
    private String shape = "";
    private ShaderNode shown;

    NodeView(ShaderNode node, NodeHost host) {
        this.id = node.id();
        this.type = node.type();
        this.host = host;
        getStyleClass().add("node-view");
        setMinWidth(type.width());
        setPrefWidth(type.width());
        setMaxWidth(type.width());
        Label header = new Label(type.label());
        header.getStyleClass().add("node-header");
        header.setMaxWidth(Double.MAX_VALUE);
        header.setStyle("-fx-background-color: " + NodeColors.css(NodeColors.header(type.category())) + ";");
        outputs.getStyleClass().add("node-section");
        settings.getStyleClass().add("node-section");
        inputs.getStyleClass().add("node-section");
        getChildren().addAll(header, outputs, settings, inputs);
        for (NodeSetting setting : type.settings()) {
            settings.getChildren().add(settingWidget(setting));
        }
        settings.setManaged(!type.settings().isEmpty());
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        host.laidOut();
    }

    long id() {
        return id;
    }

    /** Shows the node's values and sockets. Layout is done at once, so socket positions can be read. */
    void update(ShaderNode node, NodeGraph graph) {
        String newShape = shapeOf(node, graph);
        boolean rebuilt = !newShape.equals(shape);
        if (rebuilt) {
            shape = newShape;
            buildSockets(node, graph);
        }
        if (rebuilt || node != shown) {
            settingRefreshers.forEach(Runnable::run);
            inputRefreshers.forEach(Runnable::run);
        }
        shown = node;
        if (rebuilt) {
            applyCss();
            layout();
        }
    }

    /** The socket's centre in the coordinates of the node's parent (the editor's world). */
    Point2D socketPoint(String name, boolean output) {
        SocketRow row = (output ? outputRows : inputRows).get(name);
        if (row == null) {
            return new Point2D(getLayoutX(), getLayoutY());
        }
        double y = row.getHeight() / 2;
        for (Node node = row; node != this; node = node.getParent()) {
            y += node.getLayoutY();
        }
        return new Point2D(getLayoutX() + (output ? type.width() : 0), getLayoutY() + y);
    }

    /** Lights the inputs that accept the link being dragged; {@code null} turns the lights off. */
    void highlightInputs(Predicate<String> accepts) {
        inputRows.forEach((name, row) -> row.highlight(accepts != null && accepts.test(name)));
    }

    void setSelected(boolean selected, boolean active) {
        getStyleClass().removeAll("selected", "active");
        if (active) {
            getStyleClass().add("active");
        } else if (selected) {
            getStyleClass().add("selected");
        }
    }

    // ---- Sockets ----------------------------------------------------------------------------

    private static String shapeOf(ShaderNode node, NodeGraph graph) {
        StringBuilder text = new StringBuilder();
        for (NodeSocket socket : node.shownInputs()) {
            text.append(socket.name()).append(graph.linkInto(node.id(), socket.name()).isPresent() ? '*' : ' ')
                    .append('|');
        }
        text.append('>');
        node.shownOutputs().forEach(socket -> text.append(socket.name()).append('|'));
        return text.toString();
    }

    private void buildSockets(ShaderNode node, NodeGraph graph) {
        outputs.getChildren().clear();
        inputs.getChildren().clear();
        outputRows.clear();
        inputRows.clear();
        inputRefreshers.clear();
        for (NodeSocket socket : node.shownOutputs()) {
            SocketRow row = new SocketRow(new SocketRow.Socket(id, socket.name(), true, socket.type()),
                    new Label(socket.name()));
            outputRows.put(socket.name(), row);
            outputs.getChildren().add(row);
        }
        outputs.setManaged(!outputRows.isEmpty());
        for (NodeSocket socket : node.shownInputs()) {
            boolean showsValue = socket.hasValue() && graph.linkInto(id, socket.name()).isEmpty();
            SocketRow.Socket key = new SocketRow.Socket(id, socket.name(), false, socket.type());
            Slot slot = new Slot(host, id, true, socket.name());
            if (showsValue && socket.defaultValue() instanceof NodeValue.Scalar) {
                add(socket, new SocketRow(key, ValueWidgets.number(socket.name(), socket.min(), socket.max(), slot,
                        inputRefreshers)));
            } else if (showsValue && socket.defaultValue() instanceof NodeValue.Rgb) {
                add(socket, new SocketRow(key, ValueWidgets.color(socket.name(), slot, inputRefreshers)));
            } else if (showsValue) {
                add(socket, new SocketRow(key, new Label(socket.name())));
                inputs.getChildren().add(ValueWidgets.vector(socket.name(), slot, inputRefreshers));
            } else {
                add(socket, new SocketRow(key, new Label(socket.name())));
            }
        }
    }

    private void add(NodeSocket socket, SocketRow row) {
        inputRows.put(socket.name(), row);
        inputs.getChildren().add(row);
    }

    // ---- Settings ---------------------------------------------------------------------------

    private Node settingWidget(NodeSetting setting) {
        Slot slot = new Slot(host, id, false, setting.name());
        return switch (setting.defaultValue()) {
            case NodeValue.Choice choice -> choice(setting, slot);
            case NodeValue.Toggle toggle -> toggle(setting, slot);
            case NodeValue.Scalar scalar -> ValueWidgets.number(setting.name(), setting.min(), setting.max(), slot,
                    settingRefreshers);
            case NodeValue.Rgb rgb -> ValueWidgets.color(setting.name(), slot, settingRefreshers);
            case NodeValue.Image image -> new ImageSetting(slot, host, settingRefreshers);
            case NodeValue.Ramp ramp -> new RampEditor(slot, settingRefreshers);
            case NodeValue.Xyz xyz -> ValueWidgets.vector(setting.name(), slot, settingRefreshers);
        };
    }

    private Node choice(NodeSetting setting, Slot slot) {
        ComboBox<String> combo = new ComboBox<>();
        combo.getItems().addAll(setting.options());
        combo.setMaxWidth(Double.MAX_VALUE);
        boolean[] showing = { false };
        combo.valueProperty().addListener((observable, old, chosen) -> {
            if (!showing[0] && chosen != null) {
                slot.set(new NodeValue.Choice(chosen));
                slot.done(setting.name());
            }
        });
        settingRefreshers.add(() -> {
            if (slot.get() instanceof NodeValue.Choice choice) {
                showing[0] = true;
                combo.setValue(choice.option());
                showing[0] = false;
            }
        });
        return combo;
    }

    private Node toggle(NodeSetting setting, Slot slot) {
        CheckBox box = new CheckBox(setting.name());
        box.setOnAction(event -> {
            slot.set(new NodeValue.Toggle(box.isSelected()));
            slot.done(setting.name());
        });
        settingRefreshers.add(() -> {
            if (slot.get() instanceof NodeValue.Toggle toggle) {
                box.setSelected(toggle.on());
            }
        });
        return box;
    }
}
