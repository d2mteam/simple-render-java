package com.simplerender.ui.panel;

import com.simplerender.animation.Rig;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/**
 * The "Object" tab: name, visibility, position, rotation and scale of the active object in what it belongs to, and
 * whatever its content has (curve, material, light, emitter or bones).
 *
 * <p>Making the rows takes JavaFX much longer than filling them. So the last few are kept, and only {@link
 * Form#refresh filled again} for the next object that needs the same.
 */
final class ObjectProperties {
    private static final int KEPT = 4;

    private final Document document;
    private final Executor executor;
    private final StatusBar status;
    private final Runnable openNodes;
    private final Label info = new Label();
    private final VBox all = new VBox(); // the content of the rows; only one of them is visible
    private final ScrollPane scroll = new ScrollPane(all);
    private final VBox root = new VBox(info, scroll);
    private final List<Rows> kept = new ArrayList<>(); // those shown last come first

    /** The rows for an object, and what they were made for. */
    private final class Rows {
        private long shownId;
        private final VBox content = new VBox();
        private final Form<SceneObject> form = new Form<>(content, () -> document.find(shownId).orElse(null),
                document::change, document::commit);
        private final Class<?> kind;
        private final Rig rig;            // null if nothing in the object is animated
        private final List<String> bones; // those that the object can follow
        private int jobs; // in the background; what they make is for the object that was shown when they started

        Rows(SceneObject object) {
            shownId = object.id();
            kind = object.content().getClass();
            rig = rig(object);
            bones = boneNames(object);
            content.getStyleClass().add("properties");
        }

        boolean fit(SceneObject object) {
            return (object.id() == shownId || jobs == 0) && object.content().getClass() == kind
                    && rig(object) == rig && boneNames(object).equals(bones);
        }

        void show(SceneObject object) {
            if (object.id() != shownId && content.isFocusWithin()) {
                root.requestFocus(); // what is being typed is for the old object, which gets it now
            }
            shownId = object.id();
            form.refresh();
        }

        void execute(Runnable job) {
            jobs++;
            executor.execute(() -> {
                try {
                    job.run();
                } finally {
                    Platform.runLater(() -> jobs--); // after the results, which come in the same way
                }
            });
        }
    }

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
        SceneObject active = document.active().orElse(null);
        info.setText(active == null ? "Nothing is selected. Click an object in the view or in the list."
                : selected.size() == 1 ? ""
                : selected.size() + " objects selected. Changes here only affect \"" + active.name() + "\".");
        info.setManaged(!info.getText().isEmpty());
        info.setVisible(info.isManaged());
        Rows rows = active == null ? null
                : kept.stream().filter(r -> r.fit(active)).findFirst().orElseGet(() -> build(active));
        for (Node content : all.getChildren()) {
            boolean shown = rows != null && content == rows.content;
            content.setVisible(shown);
            content.setManaged(shown);
        }
        if (rows != null) {
            rows.show(active);
            kept.remove(rows);
            kept.addFirst(rows);
        }
    }

    private Rows build(SceneObject object) {
        Rows made = new Rows(object);
        kept.addFirst(made);
        all.getChildren().add(made.content);
        if (kept.size() > KEPT) {
            all.getChildren().remove(kept.removeLast().content);
        }
        Form<SceneObject> form = made.form;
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

        if (made.rig != null) {
            AnimationRows.addTo(form, document, made.rig);
        }
        if (!made.bones.isEmpty()) {
            BoneRows.addTo(form, document, BoneRows.bones(document.tree(), object));
        }
        switch (object.content()) {
            case ObjectContent.Mesh mesh -> {
                SplineRows.addTo(form);
                ModifierRows.addTo(form);
                MaterialRows.addTo(form, made::execute, status, openNodes);
            }
            case ObjectContent.Lamp lamp -> LightRows.addTo(form);
            case ObjectContent.Emitter emitter -> EmitterRows.addTo(form);
            case ObjectContent.Bones bones -> BoneRows.addHelp(form);
            case ObjectContent.Empty empty -> { }
        }
        return made;
    }

    private List<String> boneNames(SceneObject object) {
        return BoneRows.bones(document.tree(), object).stream().map(bone -> bone.id() + " " + bone.name()).toList();
    }

    /** The rig of the first animated mesh in what belongs to the object. */
    private Rig rig(SceneObject object) {
        return AnimationRows.animated(document, object).stream().findFirst().map(o -> o.motion().rig()).orElse(null);
    }
}
