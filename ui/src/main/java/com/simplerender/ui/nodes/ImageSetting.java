package com.simplerender.ui.nodes;

import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.ui.widget.LatestRunner;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/**
 * The picture setting of an Image Texture node: a button with the file name that opens a file chooser,
 * and a colour space (sRGB for colours, Non-Color for data such as roughness or normals).
 */
final class ImageSetting extends VBox {
    static final List<String> EXTENSIONS = List.of("png", "jpg", "jpeg", "bmp", "gif");
    private static final List<String> SPACES = List.of("sRGB", "Non-Color");

    private final Slot slot;
    private final NodeHost host;
    private final LatestRunner runner;
    private final Button choose = new Button();
    private final ComboBox<String> space = new ComboBox<>();
    private boolean showing;

    ImageSetting(Slot slot, NodeHost host, List<Runnable> refreshers) {
        super(3);
        this.slot = slot;
        this.host = host;
        runner = new LatestRunner(host.executor(), error -> host.status().showError("Could not load the image", error));
        choose.setMaxWidth(Double.MAX_VALUE);
        choose.setOnAction(event -> chooseFile());
        space.getItems().addAll(SPACES);
        space.setMaxWidth(Double.MAX_VALUE);
        space.valueProperty().addListener((observable, old, chosen) -> {
            if (!showing && chosen != null) {
                changeSpace(chosen);
            }
        });
        getChildren().addAll(choose, space);
        refreshers.add(this::refresh);
    }

    private void refresh() {
        NodeValue.Image image = (NodeValue.Image) slot.get();
        if (image == null) {
            return;
        }
        choose.setText(image.name() == null ? "Open Image…" : image.name());
        showing = true;
        space.setValue(image.texture() != null && image.texture().colorSpace() == TextureColorSpace.LINEAR
                ? SPACES.get(1) : SPACES.get(0));
        showing = false;
        space.setDisable(image.texture() == null);
    }

    private void changeSpace(String chosen) {
        NodeValue.Image image = (NodeValue.Image) slot.get();
        if (image.texture() != null) {
            TextureColorSpace wanted = chosen.equals(SPACES.get(1)) ? TextureColorSpace.LINEAR : TextureColorSpace.SRGB;
            slot.set(new NodeValue.Image(image.texture().withColorSpace(wanted), image.name()));
            slot.done("Image colour space");
        }
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose an image");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Images",
                EXTENSIONS.stream().map(extension -> "*." + extension).toList()));
        File file = chooser.showOpenDialog(choose.getScene().getWindow());
        if (file == null) {
            return;
        }
        Path path = file.toPath();
        NodeValue.Image old = (NodeValue.Image) slot.get();
        TextureColorSpace colorSpace = old.texture() != null ? old.texture().colorSpace() : TextureColorSpace.SRGB;
        host.status().show("Loading " + path.getFileName() + "…");
        runner.submit(() -> TextureData.load(path, colorSpace), data -> {
            slot.set(new NodeValue.Image(data, path.getFileName().toString()));
            slot.done("Load image");
            host.status().show("Loaded " + path.getFileName());
        });
    }
}
