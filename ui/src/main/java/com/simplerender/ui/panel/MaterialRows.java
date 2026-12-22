package com.simplerender.ui.panel;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.widget.StatusBar;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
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
        material.color("Base colour", MaterialData::baseColor, (m, c) -> m.with(d -> d.baseColor = c))
                .showIf(MaterialRows::plain);
        material.slider("Metallic", 0, 1, MaterialData::metallic, (m, v) -> m.with(d -> d.metallic = (float) v))
                .showIf(MaterialRows::plain);
        material.slider("Roughness", 0, 1, MaterialData::roughness, (m, v) -> m.with(d -> d.roughness = (float) v))
                .showIf(MaterialRows::plain);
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

        Form<MaterialData> textures = material.section("Textures", false, MaterialRows::plain);
        for (TextureMap map : TextureMap.values()) {
            new TextureEditor(textures, map, executor, status);
        }
    }

    /** Whether the material uses its plain values and textures (no node graph). */
    private static boolean plain(MaterialData material) {
        return material.nodes() == null;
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
