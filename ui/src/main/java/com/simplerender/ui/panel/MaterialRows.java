package com.simplerender.ui.panel;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.TextureMap;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.widget.StatusBar;
import java.util.List;
import java.util.concurrent.Executor;

/** The rows for the material of a mesh. */
final class MaterialRows {
    private MaterialRows() {
    }

    static void addTo(Form<SceneObject> object, Executor executor, StatusBar status) {
        Form<MaterialData> material = object.section("Material", true).focus(
                value -> value.content() instanceof ObjectContent.Mesh mesh ? mesh.material() : null,
                (value, edited) -> value.withContent(((ObjectContent.Mesh) value.content()).withMaterial(edited)));

        material.color("Base colour", MaterialData::baseColor, (m, c) -> m.with(d -> d.baseColor = c));
        material.slider("Metallic", 0, 1, MaterialData::metallic, (m, v) -> m.with(d -> d.metallic = (float) v));
        material.slider("Roughness", 0, 1, MaterialData::roughness, (m, v) -> m.with(d -> d.roughness = (float) v));
        material.color("Emission", MaterialData::emissiveColor, (m, c) -> m.with(d -> d.emissiveColor = c));
        material.number("Emission strength", 0.02, 0, 1000, 2, MaterialData::emissiveStrength,
                (m, v) -> m.with(d -> d.emissiveStrength = (float) v));
        material.slider("Normal strength", 0, 4, MaterialData::normalStrength,
                (m, v) -> m.with(d -> d.normalStrength = (float) v));
        material.slider("Occlusion", 0, 1, MaterialData::occlusionStrength,
                (m, v) -> m.with(d -> d.occlusionStrength = (float) v));
        material.choice("Transparency", List.of(MaterialData.AlphaMode.values()), MaterialData::alphaMode,
                (m, mode) -> m.with(d -> d.alphaMode = mode));
        material.slider("Opacity", 0, 1, MaterialData::opacity, (m, v) -> m.with(d -> d.opacity = (float) v));
        material.slider("Alpha cutoff", 0, 1, MaterialData::alphaCutoff,
                (m, v) -> m.with(d -> d.alphaCutoff = (float) v))
                .showIf(m -> m.alphaMode() == MaterialData.AlphaMode.MASK);
        material.check("Double sided", MaterialData::doubleSided, (m, on) -> m.with(d -> d.doubleSided = on));

        Form<MaterialData> textures = material.section("Textures", false);
        for (TextureMap map : TextureMap.values()) {
            new TextureEditor(textures, map, executor, status);
        }
    }
}
