package com.simplerender.ui.panel;

import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.PostProcessSettings.ToneMapper;
import com.simplerender.scene.Scene;
import com.simplerender.ui.edit.Document;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/** The "Render" tab: camera speed and every post-processing effect. */
final class RenderProperties {
    private final Form<PostProcessSettings> form;
    private final ScrollPane node;

    RenderProperties(Document document) {
        VBox content = new VBox();
        content.getStyleClass().add("properties");
        node = new ScrollPane(content);
        node.setFitToWidth(true);
        node.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        Scene scene = document.scene();
        form = new Form<>(content, document::postProcess, document::changePostProcess, document::commit);

        // The camera is not part of the undo history.
        Form<Double> camera = form.derive(() -> (double) scene.cameraMoveSpeed(),
                speed -> scene.setCameraMoveSpeed(speed.floatValue()), name -> { }).section("Camera", true);
        camera.slider("Fly speed", 0.1, 30, speed -> speed, (speed, v) -> v);

        Form<PostProcessSettings> tone = form.section("Tone mapping", true);
        tone.check("Tone mapping", s -> s.toneMapping, (s, on) -> edit(s, c -> c.toneMapping = on));
        tone.choice("Tone mapper", List.of(ToneMapper.values()), s -> s.toneMapper,
                (s, v) -> edit(s, c -> c.toneMapper = v)).showIf(s -> s.toneMapping);
        tone.slider("Exposure", 0, 5, s -> s.exposure, (s, v) -> edit(s, c -> c.exposure = (float) v));
        tone.check("Colour grading", s -> s.colorGrading, (s, on) -> edit(s, c -> c.colorGrading = on));
        tone.slider("Saturation", 0, 2, s -> s.saturation, (s, v) -> edit(s, c -> c.saturation = (float) v))
                .showIf(s -> s.colorGrading);
        tone.check("Anti-aliasing", s -> s.antiAliasing, (s, on) -> edit(s, c -> c.antiAliasing = on));

        Form<PostProcessSettings> bloom = form.section("Bloom", false);
        bloom.check("Bloom", s -> s.bloom, (s, on) -> edit(s, c -> c.bloom = on));
        bloom.slider("Strength", 0, 2, s -> s.bloomStrength, (s, v) -> edit(s, c -> c.bloomStrength = (float) v))
                .showIf(s -> s.bloom);
        bloom.number("Threshold", 0.01, 0, 100, 2, s -> s.bloomThreshold,
                (s, v) -> edit(s, c -> c.bloomThreshold = (float) v)).showIf(s -> s.bloom);
        bloom.slider("Radius", 0, 1, s -> s.bloomRadius, (s, v) -> edit(s, c -> c.bloomRadius = (float) v))
                .showIf(s -> s.bloom);

        Form<PostProcessSettings> lens = form.section("Lens", false);
        lens.check("Depth of field", s -> s.depthOfField, (s, on) -> edit(s, c -> c.depthOfField = on));
        lens.number("Focus distance", 0.05, 0.01, 10000, 2, s -> s.dofFocus,
                (s, v) -> edit(s, c -> c.dofFocus = (float) v)).showIf(s -> s.depthOfField);
        lens.slider("Blur size", 0, 10, s -> s.dofScale, (s, v) -> edit(s, c -> c.dofScale = (float) v))
                .showIf(s -> s.depthOfField);
        lens.check("Motion blur", s -> s.motionBlur, (s, on) -> edit(s, c -> c.motionBlur = on));
        lens.slider("Blur strength", 0, 1, s -> s.motionBlurStrength,
                (s, v) -> edit(s, c -> c.motionBlurStrength = (float) v)).showIf(s -> s.motionBlur);
        lens.check("Vignette", s -> s.vignette, (s, on) -> edit(s, c -> c.vignette = on));
        lens.slider("Vignette strength", 0, 1, s -> s.vignetteIntensity,
                (s, v) -> edit(s, c -> c.vignetteIntensity = (float) v)).showIf(s -> s.vignette);
        lens.check("Film grain", s -> s.filmGrain, (s, on) -> edit(s, c -> c.filmGrain = on));
        lens.slider("Grain strength", 0, 0.5, s -> s.filmGrainIntensity,
                (s, v) -> edit(s, c -> c.filmGrainIntensity = (float) v)).showIf(s -> s.filmGrain);

        Form<PostProcessSettings> occlusion = form.section("Ambient occlusion", false);
        occlusion.check("Ambient occlusion", s -> s.ssao, (s, on) -> edit(s, c -> c.ssao = on));
        occlusion.slider("Strength", 0, 2, s -> s.ssaoStrength, (s, v) -> edit(s, c -> c.ssaoStrength = (float) v))
                .showIf(s -> s.ssao);
        occlusion.number("Radius", 0.01, 0.01, 100, 2, s -> s.ssaoRadius,
                (s, v) -> edit(s, c -> c.ssaoRadius = (float) v)).showIf(s -> s.ssao);
        form.refresh();
    }

    Node node() {
        return node;
    }

    void refresh() {
        form.refresh();
    }

    /** A copy of the settings with one thing changed. */
    private static PostProcessSettings edit(PostProcessSettings settings,
            Consumer<PostProcessSettings> change) {
        PostProcessSettings copy = settings.copy();
        change.accept(copy);
        return copy;
    }
}
