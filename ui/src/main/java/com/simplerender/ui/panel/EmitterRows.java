package com.simplerender.ui.panel;

import com.simplerender.particle.EmitterPreset;
import com.simplerender.particle.EmitterSettings;
import com.simplerender.particle.EmitterSettings.Blend;
import com.simplerender.particle.EmitterSettings.Look;
import com.simplerender.particle.EmitterSettings.Shape;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/** The rows for a particle emitter, in groups. */
final class EmitterRows {
    private EmitterRows() {
    }

    static void addTo(Form<SceneObject> object) {
        Form<SceneObject> top = object.section("Emitter", true);
        ComboBox<EmitterPreset> preset = Form.combo(List.of(EmitterPreset.values()));
        preset.setValue(EmitterPreset.FIRE);
        Button load = new Button("Load");
        load.setOnAction(event -> {
            object.set(object.value().withContent(new ObjectContent.Emitter(preset.getValue().settings())));
            object.done("Load preset");
        });
        HBox presetBox = new HBox(6, preset, load);
        HBox.setHgrow(preset, Priority.ALWAYS);
        top.add("Preset", presetBox, value -> { });

        Form<EmitterSettings> emission = focus(top);
        emission.number("Rate", 1, 0, 100000, 1, EmitterSettings::rate, (s, v) -> s.with(d -> d.rate = (float) v));
        emission.number("Max particles", 10, 1, 1_000_000, 0, EmitterSettings::maxParticles,
                (s, v) -> s.with(d -> d.maxParticles = (int) v));
        emission.number("Lifetime", 0.02, 0.01, 1000, 2, EmitterSettings::lifetime,
                (s, v) -> s.with(d -> d.lifetime = (float) v));
        emission.slider("Lifetime variation", 0, 1, EmitterSettings::lifetimeRandomness,
                (s, v) -> s.with(d -> d.lifetimeRandomness = (float) v));
        emission.choice("Shape", List.of(Shape.values()), EmitterSettings::shape, (s, v) -> s.with(d -> d.shape = v));
        emission.vector("Shape size", 0.01, 2, EmitterSettings::shapeSize, (s, v) -> s.with(d -> d.shapeSize = v))
                .showIf(s -> s.shape() != Shape.POINT);
        emission.slider("Spread angle", 0, 180, EmitterSettings::spreadDegrees,
                (s, v) -> s.with(d -> d.spreadDegrees = (float) v));

        object.section("Motion", false, value -> true, rows -> addMotion(focus(rows)));
        object.section("Appearance", false, value -> true, rows -> addAppearance(focus(rows)));
        object.section("Floor", false, value -> true, rows -> addFloor(focus(rows)));
    }

    private static void addMotion(Form<EmitterSettings> motion) {
        motion.number("Speed", 0.02, 0, 1000, 2, EmitterSettings::speed, (s, v) -> s.with(d -> d.speed = (float) v));
        motion.slider("Speed variation", 0, 1, EmitterSettings::speedRandomness,
                (s, v) -> s.with(d -> d.speedRandomness = (float) v));
        motion.number("Gravity", 0.02, -100, 100, 2, EmitterSettings::gravity,
                (s, v) -> s.with(d -> d.gravity = (float) v));
        motion.vector("Wind", 0.02, 2, EmitterSettings::wind, (s, v) -> s.with(d -> d.wind = v));
        motion.number("Drag", 0.01, 0, 100, 2, EmitterSettings::drag, (s, v) -> s.with(d -> d.drag = (float) v));
        motion.number("Turbulence", 0.02, 0, 100, 2, EmitterSettings::turbulence,
                (s, v) -> s.with(d -> d.turbulence = (float) v));
    }

    private static void addAppearance(Form<EmitterSettings> look) {
        look.number("Start size", 0.005, 0, 1000, 3, EmitterSettings::startSize,
                (s, v) -> s.with(d -> d.startSize = (float) v));
        look.number("End size", 0.005, 0, 1000, 3, EmitterSettings::endSize,
                (s, v) -> s.with(d -> d.endSize = (float) v));
        look.slider("Size variation", 0, 1, EmitterSettings::sizeRandomness,
                (s, v) -> s.with(d -> d.sizeRandomness = (float) v));
        look.colorWithOpacity("Start colour", EmitterSettings::startColor, (s, c) -> s.with(d -> d.startColor = c));
        look.colorWithOpacity("Middle colour", EmitterSettings::middleColor, (s, c) -> s.with(d -> d.middleColor = c));
        look.colorWithOpacity("End colour", EmitterSettings::endColor, (s, c) -> s.with(d -> d.endColor = c));
        look.number("Brightness", 0.02, 0, 1000, 2, EmitterSettings::brightness,
                (s, v) -> s.with(d -> d.brightness = (float) v));
        look.choice("Look", List.of(Look.values()), EmitterSettings::look, (s, v) -> s.with(d -> d.look = v));
        look.choice("Blend", List.of(Blend.values()), EmitterSettings::blend, (s, v) -> s.with(d -> d.blend = v));
    }

    private static void addFloor(Form<EmitterSettings> floor) {
        floor.check("Collide with floor", EmitterSettings::floorCollision,
                (s, on) -> s.with(d -> d.floorCollision = on));
        floor.number("Floor height", 0.02, -10000, 10000, 2, EmitterSettings::floorHeight,
                (s, v) -> s.with(d -> d.floorHeight = (float) v)).showIf(EmitterSettings::floorCollision);
        floor.slider("Bounce", 0, 1, EmitterSettings::bounce, (s, v) -> s.with(d -> d.bounce = (float) v))
                .showIf(EmitterSettings::floorCollision);
    }

    private static Form<EmitterSettings> focus(Form<SceneObject> form) {
        return form.focus(
                value -> value.content() instanceof ObjectContent.Emitter emitter ? emitter.settings() : null,
                (value, edited) -> value.withContent(new ObjectContent.Emitter(edited)));
    }
}
