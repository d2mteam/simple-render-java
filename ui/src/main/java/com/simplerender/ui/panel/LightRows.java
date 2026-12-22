package com.simplerender.ui.panel;

import com.simplerender.scene.Light;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.util.List;

/** The rows for a light: only the fields its type uses. */
final class LightRows {
    private LightRows() {
    }

    static void addTo(Form<SceneObject> object) {
        Form<Light> light = object.section("Light", true).focus(
                value -> value.content() instanceof ObjectContent.Lamp lamp ? lamp.light() : null,
                (value, edited) -> value.withContent(new ObjectContent.Lamp(edited)));

        light.choice("Type", List.of(Light.Type.values()), Light::type, (l, type) -> l.with(d -> d.type = type));
        light.color("Colour", Light::color, (l, c) -> l.with(d -> d.color = c));
        light.number("Intensity", 0.05, 0, 100000, 2, Light::intensity, (l, v) -> l.with(d -> d.intensity = (float) v));
        light.number("Range", 0.1, 0.01, 100000, 1, Light::range, (l, v) -> l.with(d -> d.range = (float) v))
                .showIf(l -> l.type() != Light.Type.SUN);
        light.slider("Inner angle", 0, 89, Light::innerAngleDegrees,
                (l, v) -> l.with(d -> d.innerAngleDegrees = (float) v)).showIf(l -> l.type() == Light.Type.SPOT);
        light.slider("Outer angle", 1, 90, Light::outerAngleDegrees,
                (l, v) -> l.with(d -> d.outerAngleDegrees = (float) v)).showIf(l -> l.type() == Light.Type.SPOT);
        light.number("Width", 0.02, 0.01, 1000, 2, Light::width, (l, v) -> l.with(d -> d.width = (float) v))
                .showIf(l -> l.type() == Light.Type.AREA);
        light.number("Height", 0.02, 0.01, 1000, 2, Light::height, (l, v) -> l.with(d -> d.height = (float) v))
                .showIf(l -> l.type() == Light.Type.AREA);
        light.check("Casts shadow", Light::castsShadow, (l, on) -> l.with(d -> d.castsShadow = on));
        light.slider("Shadow softness", 0, 1, Light::shadowSoftness,
                (l, v) -> l.with(d -> d.shadowSoftness = (float) v)).showIf(Light::castsShadow);
    }
}
