package com.simplerender.ui.panel;

import com.simplerender.animation.Bone;
import com.simplerender.animation.Rig;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/**
 * The "Object" tab: name, visibility, position, rotation and scale of the active object in what it belongs to, and
 * whatever its content has (curve, material, light, emitter or bones).
 *
 * <p>The rows are made once for each object and kept up to date with {@link Form#refresh}; they
 * are made again only when another object, or an object of another kind, becomes active.
 */
final class ObjectProperties {
    private final Document document;
    private final Executor executor;
    private final StatusBar status;
    private final Runnable openNodes;
    private final Label info = new Label();
    private final ScrollPane scroll = new ScrollPane();
    private final VBox root = new VBox(info, scroll);
    private Form<SceneObject> form;
    private long shownId = -1;
    private Class<?> shownKind;
    private Rig shownRig; // null if nothing in the object is animated
    private List<String> shownBones; // the names of those that the object can follow

    ObjectProperties(Document document, Executor executor, StatusBar status, Runnable openNodes) {
        this.document = document;
        this.executor = executor;
        this.status = status;
        this.openNodes = openNodes;
        info.getStyleClass().add("hint");
        info.setWrapText(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);
    }

    Node node() {
        return root;
    }

    /** Call after anything in the document changed. */
    void refresh() {
        List<SceneObject> selected = document.selection();
        Optional<SceneObject> active = document.active();
        if (active.isEmpty()) {
            form = null;
            shownId = -1;
            scroll.setContent(null);
            info.setText("Nothing is selected. Click an object in the view or in the list.");
            return;
        }
        info.setText(selected.size() > 1
                ? selected.size() + " objects selected. Changes here only affect \"" + active.get().name() + "\"."
                : "");
        info.setManaged(!info.getText().isEmpty());
        info.setVisible(info.isManaged());
        SceneObject object = active.get();
        if (object.id() != shownId || object.content().getClass() != shownKind || rig(object) != shownRig
                || !boneNames(object).equals(shownBones)) {
            build(object);
        } else {
            form.refresh();
        }
    }

    private void build(SceneObject object) {
        long id = object.id();
        shownId = id;
        shownKind = object.content().getClass();
        shownRig = rig(object);
        shownBones = boneNames(object);
        VBox content = new VBox();
        content.getStyleClass().add("properties");
        form = new Form<>(content, () -> document.find(id).orElse(null), document::change, document::commit);

        Form<SceneObject> basics = form.section("Object", true);
        basics.text("Name", SceneObject::name, SceneObject::withName);
        basics.check("Visible", SceneObject::visible, SceneObject::withVisible);
        Label parent = new Label();
        basics.add("Belongs to", parent, o -> parent.setText(
                document.tree().parent(o).map(SceneObject::name).orElse(""))).showIf(o ->
                        document.tree().parent(o).isPresent());

        Form<SceneObject> transform = form.section("Transform", true);
        transform.vector("Position", 0.01, 3, o -> o.transform().position(),
                (o, v) -> o.withTransform(o.transform().withPosition(v)));
        transform.vector("Rotation", 0.5, 1, o -> o.transform().rotationDegrees(),
                (o, v) -> o.withTransform(o.transform().withRotation(v)));
        transform.vector("Scale", 0.01, 3, o -> o.transform().scale(),
                (o, v) -> o.withTransform(o.transform().withScale(v)));

        if (shownRig != null) {
            AnimationRows.addTo(form, document, shownRig);
        }
        if (!shownBones.isEmpty()) {
            BoneRows.addTo(form, document, BoneRows.bones(document.tree(), object));
        }
        switch (object.content()) {
            case ObjectContent.Mesh mesh -> {
                SplineRows.addTo(form);
                ModifierRows.addTo(form);
                MaterialRows.addTo(form, executor, status, openNodes);
            }
            case ObjectContent.Lamp lamp -> LightRows.addTo(form);
            case ObjectContent.Emitter emitter -> EmitterRows.addTo(form);
            case ObjectContent.Bones bones -> BoneRows.addHelp(form);
            case ObjectContent.Empty empty -> { }
        }
        scroll.setContent(content);
        form.refresh();
    }

    private List<String> boneNames(SceneObject object) {
        return BoneRows.bones(document.tree(), object).stream().map(Bone::name).toList();
    }

    /** The rig of the first animated mesh in what belongs to the object. */
    private Rig rig(SceneObject object) {
        return AnimationRows.animated(document, object).stream().findFirst().map(o -> o.motion().rig()).orElse(null);
    }
}
