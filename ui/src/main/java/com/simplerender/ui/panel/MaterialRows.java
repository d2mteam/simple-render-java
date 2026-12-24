package com.simplerender.ui.panel;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.widget.LatestRunner;
import com.simplerender.ui.widget.StatusBar;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.VBox;

/** The rows for the material of a mesh. */
final class MaterialRows {
    private MaterialRows() {
    }

    /** @param openNodes shows the node editor */
    static void addTo(Form<SceneObject> object, Executor executor, StatusBar status, Runnable openNodes) {
        Form<MaterialData> material = object.section("Material", true).focus(
                value -> value.content() instanceof ObjectContent.Mesh mesh ? mesh.material() : null,
                (value, edited) -> value.withContent(((ObjectContent.Mesh) value.content()).withMaterial(edited)));

        addNodesRows(material, openNodes);
        addPresetRow(material,
                new LatestRunner(executor, error -> status.showError("Could not make the material", error)));
        material.color("Base colour", MaterialData::baseColor, (m, c) -> m.with(d -> d.baseColor = c))
                .showIf(MaterialRows::plain);
        material.slider("Metallic", 0, 1, MaterialData::metallic, (m, v) -> m.with(d -> d.metallic = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Roughness", 0, 1, MaterialData::roughness, (m, v) -> m.with(d -> d.roughness = (float) v))
                .showIf(MaterialRows::plain);
        addPrincipledRows(material);
        material.color("Emission", MaterialData::emissiveColor, (m, c) -> m.with(d -> d.emissiveColor = c))
                .showIf(MaterialRows::plain);
        material.number("Emission strength", 0.02, 0, 1000, 2, MaterialData::emissiveStrength,
                (m, v) -> m.with(d -> d.emissiveStrength = (float) v)).showIf(MaterialRows::plain);
        material.slider("Normal strength", 0, 4, MaterialData::normalStrength,
                (m, v) -> m.with(d -> d.normalStrength = (float) v)).showIf(MaterialRows::plain);
        material.slider("Occlusion", 0, 1, MaterialData::occlusionStrength,
                (m, v) -> m.with(d -> d.occlusionStrength = (float) v)).showIf(MaterialRows::plain);
        material.choice("Transparency", List.of(MaterialData.AlphaMode.values()), MaterialData::alphaMode,
                (m, mode) -> m.with(d -> d.alphaMode = mode));
        material.slider("Opacity", 0, 1, MaterialData::opacity, (m, v) -> m.with(d -> d.opacity = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Alpha cutoff", 0, 1, MaterialData::alphaCutoff,
                (m, v) -> m.with(d -> d.alphaCutoff = (float) v))
                .showIf(m -> m.alphaMode() == MaterialData.AlphaMode.MASK);
        material.check("Double sided", MaterialData::doubleSided, (m, on) -> m.with(d -> d.doubleSided = on));

        material.section("Textures", false, MaterialRows::plain, textures -> {
            for (TextureMap map : TextureMap.values()) {
                new TextureEditor(textures, map, executor, status);
            }
        });
    }

    /** Whether the material uses its plain values and textures (no node graph). */
    private static boolean plain(MaterialData material) {
        return material.nodes() == null;
    }

    /** The menu of ready-made materials, in groups. One click replaces everything but "Double sided". */
    private static void addPresetRow(Form<MaterialData> material, LatestRunner runner) {
        MenuButton button = new MenuButton("Choose…");
        button.setMaxWidth(Double.MAX_VALUE);
        for (MaterialPreset.Group group : MaterialPreset.Group.values()) {
            button.getItems().add(new Menu(Names.of(group)));
        }
        for (MaterialPreset preset : MaterialPreset.values()) {
            MenuItem item = new MenuItem(Names.of(preset));
            item.setOnAction(event -> runner.submit(preset::material, made -> {
                MaterialData old = material.value();
                if (old != null) { // else the object was deleted meanwhile
                    material.set(made.with(d -> d.doubleSided = old.doubleSided()));
                    material.done("Material preset");
                }
            }));
            ((Menu) button.getItems().get(preset.group().ordinal())).getItems().add(item);
        }
        material.add("Preset", button, value -> { }).showIf(MaterialRows::plain);
    }

    /** The values of the principled material that only some materials need; most are 0 for the others. */
    private static void addPrincipledRows(Form<MaterialData> material) {
        material.slider("Specular", 0, 1, MaterialData::specular, (m, v) -> m.with(d -> d.specular = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Specular tint", 0, 1, MaterialData::specularTint,
                (m, v) -> m.with(d -> d.specularTint = (float) v)).showIf(MaterialRows::plain);
        material.slider("Transmission", 0, 1, MaterialData::transmission,
                (m, v) -> m.with(d -> d.transmission = (float) v)).showIf(MaterialRows::plain);
        material.number("IOR", 0.005, 1, 3, 3, MaterialData::ior, (m, v) -> m.with(d -> d.ior = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Subsurface", 0, 1, MaterialData::subsurface, (m, v) -> m.with(d -> d.subsurface = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Anisotropic", 0, 1, MaterialData::anisotropic,
                (m, v) -> m.with(d -> d.anisotropic = (float) v)).showIf(MaterialRows::plain);
        material.slider("Highlight angle", -180, 180, MaterialData::anisotropicRotation,
                (m, v) -> m.with(d -> d.anisotropicRotation = (float) v))
                .showIf(m -> plain(m) && m.anisotropic() > 0);
        material.slider("Sheen", 0, 1, MaterialData::sheen, (m, v) -> m.with(d -> d.sheen = (float) v))
                .showIf(MaterialRows::plain);
        material.color("Sheen colour", MaterialData::sheenColor, (m, c) -> m.with(d -> d.sheenColor = c))
                .showIf(m -> plain(m) && m.sheen() > 0);
        material.slider("Sheen roughness", 0, 1, MaterialData::sheenRoughness,
                (m, v) -> m.with(d -> d.sheenRoughness = (float) v)).showIf(m -> plain(m) && m.sheen() > 0);
        material.slider("Clearcoat", 0, 1, MaterialData::clearcoat, (m, v) -> m.with(d -> d.clearcoat = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Coat roughness", 0, 1, MaterialData::clearcoatRoughness,
                (m, v) -> m.with(d -> d.clearcoatRoughness = (float) v)).showIf(m -> plain(m) && m.clearcoat() > 0);
    }

    /** The "Use Nodes" switch; while it is on, the node editor takes over the values and textures. */
    private static void addNodesRows(Form<MaterialData> material, Runnable openNodes) {
        CheckBox use = new CheckBox();
        use.setOnAction(event -> {
            MaterialData value = material.value();
            material.set(value.with(d -> d.nodes = use.isSelected() ? MaterialNodes.fromMaterial(value) : null));
            material.done("Use nodes");
            if (use.isSelected()) {
                openNodes.run();
            }
        });
        material.add("Use Nodes", use, value -> use.setSelected(value.nodes() != null));

        Button open = new Button("Open node editor");
        open.setOnAction(event -> openNodes.run());
        Label note = new Label("Edited in the node editor");
        note.getStyleClass().add("hint");
        material.node(new VBox(4, note, open), value -> { }).showIf(value -> value.nodes() != null);
    }
}
