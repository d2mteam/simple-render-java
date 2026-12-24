package com.simplerender.ui.panel;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.ProceduralTexture;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.UvTransform;
import com.simplerender.ui.widget.LatestRunner;
import com.simplerender.ui.widget.StatusBar;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * The settings of one texture of a material in a small collapsed box: none, an image file or a
 * generated pattern, plus how it sits on the surface.
 *
 * <p>Images and patterns are made on a background thread. While a pattern setting is dragged, only
 * the newest one is generated, and the undo step ends when it has arrived.
 */
final class TextureEditor {
    private enum Source {
        NONE, IMAGE, NOISE, VORONOI, BRICK, CHECKER, WEAVE
    }

    private static final List<TextureMap> SINGLE_CHANNEL =
            List.of(TextureMap.METALLIC, TextureMap.ROUGHNESS, TextureMap.OCCLUSION, TextureMap.ALPHA);
    private static final List<Integer> RESOLUTIONS = List.of(64, 128, 256, 512, 1024, 2048);
    /** The files that images were read from here. */
    private static final Map<TextureData, String> FILES = new WeakHashMap<>();

    private final TextureMap map;
    private final Form<MaterialData> material;
    private final LatestRunner runner;
    private final StatusBar status;
    private ProceduralTexture requested; // the newest pattern settings, until their picture has arrived

    TextureEditor(Form<MaterialData> material, TextureMap map, Executor executor, StatusBar status) {
        this.map = map;
        this.material = material;
        this.status = status;
        runner = new LatestRunner(executor, error -> {
            requested = null;
            material.refresh(); // shows the real state again
            status.showError("Could not make the texture", error);
        });
        material.section(value -> Names.of(map) + ": " + Names.of(sourceOf(value)), false, value -> true,
                this::addRows);
    }

    private void addRows(Form<MaterialData> rows) {
        ComboBox<Source> source = Form.combo(List.of(Source.values()));
        boolean[] showing = { false };
        source.valueProperty().addListener((observable, old, chosen) -> {
            if (!showing[0] && chosen != null) {
                choose(chosen, source.getScene().getWindow());
            }
        });
        rows.add("Source", source, value -> {
            showing[0] = true;
            source.setValue(sourceOf(value));
            showing[0] = false;
        });

        Label file = new Label();
        Button choose = new Button("Choose…");
        choose.setOnAction(event -> chooseImage(choose.getScene().getWindow()));
        HBox fileBox = new HBox(6, file, choose);
        HBox.setHgrow(file, Priority.ALWAYS);
        rows.add("File", fileBox, value -> file.setText(value.texture(map)
                .map(slot -> FILES.get(slot.texture())).orElse("image")))
                .showIf(value -> sourceOf(value) == Source.IMAGE);

        addPatternRows(rows);

        Form<TextureSlot> slot = rows.focus(value -> value.texture(map).orElse(null),
                (value, edited) -> value.withTexture(map, edited));
        slot.numbers("Tiling", 2, 0.01, 3, s -> new double[] { s.uvTransform().tilingU(), s.uvTransform().tilingV() },
                (s, n) -> s.withUvTransform(new UvTransform(s.uvTransform().offsetU(), s.uvTransform().offsetV(),
                        (float) n[0], (float) n[1], s.uvTransform().rotationDegrees())));
        slot.numbers("Offset", 2, 0.005, 3, s -> new double[] { s.uvTransform().offsetU(), s.uvTransform().offsetV() },
                (s, n) -> s.withUvTransform(new UvTransform((float) n[0], (float) n[1], s.uvTransform().tilingU(),
                        s.uvTransform().tilingV(), s.uvTransform().rotationDegrees())));
        slot.number("Rotation", 0.5, -3600, 3600, 1, s -> s.uvTransform().rotationDegrees(),
                (s, n) -> s.withUvTransform(new UvTransform(s.uvTransform().offsetU(), s.uvTransform().offsetV(),
                        s.uvTransform().tilingU(), s.uvTransform().tilingV(), (float) n)));
        if (SINGLE_CHANNEL.contains(map)) {
            slot.choice("Channel", List.of(TextureSlot.Channel.values()), TextureSlot::channel,
                    TextureSlot::withChannel);
        }
    }

    private void addPatternRows(Form<MaterialData> rows) {
        // Edits of pattern settings go through the background runner instead of straight into the material.
        Form<ProceduralTexture> pattern = rows.derive(
                () -> requested != null ? requested : material.value() == null ? null
                        : material.value().texture(map).map(TextureSlot::generator).orElse(null),
                this::generate, name -> runner.afterNewest(() -> material.done(name)));
        pattern.color("Colour A", ProceduralTexture::colorA, (p, c) -> p.with(d -> d.colorA = c));
        pattern.color("Colour B", ProceduralTexture::colorB, (p, c) -> p.with(d -> d.colorB = c));
        pattern.number("Scale", 0.1, 1, 256, 0, p -> p.scale(), (p, n) -> p.with(d -> d.scale = (int) n));
        pattern.number("Octaves", 0.05, 1, 8, 0, p -> p.detail(), (p, n) -> p.with(d -> d.detail = (int) n))
                .showIf(p -> p.kind() == ProceduralTexture.Kind.NOISE);
        pattern.number("Threads over", 0.05, 1, 8, 0, p -> p.detail(), (p, n) -> p.with(d -> d.detail = (int) n))
                .showIf(p -> p.kind() == ProceduralTexture.Kind.WEAVE);
        pattern.slider("Gap", 0.0, 0.5, p -> p.gap(), (p, n) -> p.with(d -> d.gap = (float) n))
                .showIf(p -> p.kind() == ProceduralTexture.Kind.BRICK || p.kind() == ProceduralTexture.Kind.VORONOI);
        pattern.slider("Randomness", 0.0, 1.0, p -> p.randomness(), (p, n) -> p.with(d -> d.randomness = (float) n))
                .showIf(p -> p.kind() == ProceduralTexture.Kind.BRICK || p.kind() == ProceduralTexture.Kind.VORONOI
                        || p.kind() == ProceduralTexture.Kind.WEAVE);
        pattern.number("Seed", 0.1, 0, 9999, 0, p -> p.seed(), (p, n) -> p.with(d -> d.seed = (int) n));
        pattern.choice("Resolution", RESOLUTIONS, p -> p.resolution(), (p, n) -> p.with(d -> d.resolution = n));
    }

    // ---- Choosing what the texture is -------------------------------------------------------

    private void choose(Source chosen, Window window) {
        switch (chosen) {
            case NONE -> {
                requested = null;
                runner.submit(() -> null, nothing -> { }); // an older picture still on its way must not come back
                material.set(material.value().withTexture(map, null));
                material.done("Remove texture");
            }
            case IMAGE -> chooseImage(window);
            default -> {
                generate(ProceduralTexture.defaults(ProceduralTexture.Kind.valueOf(chosen.name())));
                runner.afterNewest(() -> material.done("Texture"));
            }
        }
        material.refresh(); // shows the real state again if nothing was chosen
    }

    private void chooseImage(Window window) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose an image for " + Names.of(map).toLowerCase());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Images", "*.png", "*.jpg", "*.jpeg",
                "*.bmp", "*.gif"));
        File file = chooser.showOpenDialog(window);
        if (file == null) {
            return;
        }
        Path path = file.toPath();
        status.show("Loading " + path.getFileName() + "…");
        requested = null;
        runner.submit(() -> TextureData.load(path, map.colorSpace()), data -> {
            FILES.put(data, path.getFileName().toString());
            put(data, null);
            material.done("Texture image");
            status.show("Loaded " + path.getFileName());
        });
    }

    /** Makes the picture of {@code settings} in the background and puts it into the material. */
    private void generate(ProceduralTexture settings) {
        requested = settings;
        runner.submit(() -> TextureSlot.generated(settings, map).texture(), data -> {
            requested = null;
            put(data, settings);
        });
    }

    /** Uses a new picture, keeping how the old one sat on the surface. */
    private void put(TextureData data, ProceduralTexture generator) {
        MaterialData value = material.value();
        if (value == null) {
            return; // the object was deleted meanwhile
        }
        TextureSlot old = value.texture(map).orElse(null);
        TextureSlot slot = old == null ? new TextureSlot(data, null, 0, null, null, generator)
                : new TextureSlot(data, old.sampler(), old.texCoord(), old.uvTransform(), old.channel(), generator);
        material.set(value.withTexture(map, slot));
    }

    private Source sourceOf(MaterialData value) {
        return value.texture(map)
                .map(slot -> slot.generator() == null ? Source.IMAGE : Source.valueOf(slot.generator().kind().name()))
                .orElse(Source.NONE);
    }
}
