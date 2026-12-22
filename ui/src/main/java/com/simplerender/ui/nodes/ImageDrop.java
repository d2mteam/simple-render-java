package com.simplerender.ui.nodes;

import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;

/** Image files dropped from the file manager onto the editor: one Image Texture node per file, at the drop point. */
final class ImageDrop {
    private final NodeEditor editor;

    ImageDrop(NodeEditor editor, Node target) {
        this.editor = editor;
        target.setOnDragOver(this::dragOver);
        target.setOnDragDropped(this::dropped);
    }

    private void dragOver(DragEvent event) {
        if (editor.graph() != null && event.getDragboard().hasFiles()
                && event.getDragboard().getFiles().stream().anyMatch(ImageDrop::isImage)) {
            event.acceptTransferModes(TransferMode.COPY);
        }
        event.consume();
    }

    /** The files are read in the background; the nodes appear when all of them are loaded. */
    private void dropped(DragEvent event) {
        List<File> files = event.getDragboard().getFiles().stream().filter(ImageDrop::isImage).toList();
        Point2D at = editor.toWorld(event.getSceneX(), event.getSceneY());
        event.setDropCompleted(!files.isEmpty());
        event.consume();
        editor.statusBar().show("Loading " + files.size() + " image(s)…");
        editor.executor().execute(() -> {
            List<NodeValue.Image> loaded = new ArrayList<>();
            try {
                for (File file : files) {
                    loaded.add(new NodeValue.Image(TextureData.load(file.toPath(), TextureColorSpace.SRGB),
                            file.getName()));
                }
            } catch (Exception | OutOfMemoryError e) {
                Platform.runLater(() -> editor.statusBar().showError("Could not load the image", e));
                return;
            }
            Platform.runLater(() -> addNodes(loaded, at));
        });
    }

    private void addNodes(List<NodeValue.Image> images, Point2D at) {
        NodeGraph graph = editor.graph();
        if (graph == null) {
            return;
        }
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < images.size(); i++) {
            ShaderNode node = ShaderNode.of(graph.nextId(), NodeType.IMAGE_TEXTURE, (float) at.getX() + 30 * i,
                    (float) at.getY() + 30 * i).withSetting("Image", images.get(i));
            graph = graph.withNode(node);
            ids.add(node.id());
        }
        editor.set(graph);
        editor.select(ids);
        editor.commit("Add image textures");
        editor.statusBar().show("Added " + images.size() + " image texture(s)");
    }

    private static boolean isImage(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        return ImageSetting.EXTENSIONS.stream().anyMatch(extension -> name.endsWith("." + extension));
    }
}
