package com.simplerender.ui.panel;

import com.simplerender.asset.HdrImage;
import com.simplerender.scene.Environment;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.LatestRunner;
import com.simplerender.ui.widget.StatusBar;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/** The "World" tab: the sky, a plain colour or an HDRI picture around the scene. */
final class WorldProperties {
    private final Form<Environment> form;
    private final ScrollPane node;
    private final LatestRunner runner;
    private final StatusBar status;
    /** The file names of the pictures chosen since the program started; a project file keeps none. */
    private final Map<HdrImage, String> hdriNames = new WeakHashMap<>();

    WorldProperties(Document document, Executor executor, StatusBar status) {
        this.status = status;
        runner = new LatestRunner(executor, error -> status.showError("Could not load the HDRI", error));
        VBox content = new VBox();
        content.getStyleClass().add("properties");
        node = new ScrollPane(content);
        node.setFitToWidth(true);
        node.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        form = new Form<>(content, document::environment, document::changeEnvironment, document::commit);

        Form<Environment> world = form.section("World", true);
        world.choice("Background", List.of(Environment.Kind.values()), Environment::kind,
                (e, kind) -> e.with(d -> d.kind = kind));
        world.color("Colour", Environment::color, (e, c) -> e.with(d -> d.color = c))
                .showIf(e -> e.kind() != Environment.Kind.SKY);
        world.number("Strength", 0.02, 0, 1000, 2, Environment::intensity,
                (e, v) -> e.with(d -> d.intensity = (float) v));
        world.slider("Sun height", 0, 90, Environment::sunElevationDegrees,
                (e, v) -> e.with(d -> d.sunElevationDegrees = (float) v)).showIf(e -> e.kind() == Environment.Kind.SKY);
        world.slider("Sun direction", 0, 360, Environment::sunAzimuthDegrees,
                (e, v) -> e.with(d -> d.sunAzimuthDegrees = (float) v)).showIf(e -> e.kind() == Environment.Kind.SKY);
        world.slider("Haze", 0, 1, Environment::haze, (e, v) -> e.with(d -> d.haze = (float) v))
                .showIf(e -> e.kind() == Environment.Kind.SKY);
        world.slider("Rotation", 0, 360, Environment::rotationDegrees,
                (e, v) -> e.with(d -> d.rotationDegrees = (float) v)).showIf(e -> e.kind() == Environment.Kind.HDRI);

        Label file = new Label();
        file.setMaxWidth(Double.MAX_VALUE);
        Button choose = new Button("Choose .hdr file…");
        choose.setOnAction(event -> chooseFile(choose));
        HBox.setHgrow(file, Priority.ALWAYS);
        world.add("HDRI", new HBox(6, file, choose), e -> file.setText(describe(e.hdri())))
                .showIf(e -> e.kind() == Environment.Kind.HDRI);
        form.refresh();
    }

    private String describe(HdrImage image) {
        if (image == null) {
            return "none";
        }
        return hdriNames.getOrDefault(image, image.width() + " x " + image.height());
    }

    Node node() {
        return node;
    }

    void refresh() {
        form.refresh();
    }

    private void chooseFile(Node owner) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose an HDRI picture");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("HDR images", "*.hdr"));
        File chosen = chooser.showOpenDialog(owner.getScene().getWindow());
        if (chosen == null) {
            return;
        }
        Path path = chosen.toPath();
        status.show("Loading " + path.getFileName() + "…");
        runner.submit(() -> HdrImage.load(path), image -> {
            hdriNames.put(image, path.getFileName().toString());
            form.set(form.value().with(d -> d.hdri = image));
            form.done("HDRI");
            status.show("Loaded " + path.getFileName());
        });
    }
}
