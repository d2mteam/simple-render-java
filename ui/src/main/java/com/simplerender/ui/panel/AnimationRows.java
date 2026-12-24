package com.simplerender.ui.panel;

import com.simplerender.animation.Clip;
import com.simplerender.animation.MeshMotion;
import com.simplerender.animation.Rig;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Label;

/** The rows for an animated model: which clip it plays, and turning it into meshes that keep still. */
final class AnimationRows {
    /** @param index in the rig's clips, or -1 for the rest pose */
    private record Choice(int index, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    private AnimationRows() {
    }

    /**
     * For an object that is an animated mesh, or that some belong to.
     *
     * @param rig of the first of them
     */
    static void addTo(Form<SceneObject> object, Document document, Rig rig) {
        Form<SceneObject> rows = object.section("Animation", true);
        List<Choice> choices = new ArrayList<>();
        choices.add(new Choice(-1, "None (rest pose)"));
        for (Clip clip : rig.clips()) {
            choices.add(new Choice(choices.size() - 1, clip.name()));
        }
        // All parts of this copy of the model change together.
        Form<SceneObject> model = rows.derive(() -> {
            List<SceneObject> parts = rows.value() == null ? List.of() : animated(document, rows.value());
            return parts.isEmpty() ? null : parts.getFirst();
        }, edited -> document.change(playing(document.objects(), edited.motion())), rows::done);
        model.choice("Clip", choices, value -> choices.get(value.motion().clip() + 1),
                (value, choice) -> withClip(value, choice.index()));

        Button convert = new Button("Convert to mesh");
        convert.setOnAction(event -> {
            document.change(animated(document, rows.value()).stream()
                    .map(part -> part.stillAt(document.scene().animationTime())).toList());
            rows.done("Convert to mesh");
        });
        rows.add("", convert, value -> { });
        Label hint = new Label("The pose of this moment becomes an ordinary mesh, which you can edit.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        rows.node(hint, value -> { });
    }

    /** The animated meshes among an object and all that belongs to it. */
    static List<SceneObject> animated(Document document, SceneObject object) {
        return document.tree().branch(object).stream().filter(part -> part.motion() != null).toList();
    }

    /** The parts of the same model as {@code chosen} that play another clip than it, changed to its clip. */
    private static List<SceneObject> playing(List<SceneObject> objects, MeshMotion chosen) {
        return objects.stream()
                .filter(o -> o.motion() != null && o.motion().rig() == chosen.rig()
                        && o.motion().copy() == chosen.copy() && o.motion().clip() != chosen.clip())
                .map(o -> withClip(o, chosen.clip()))
                .toList();
    }

    private static SceneObject withClip(SceneObject object, int clip) {
        ObjectContent.Mesh mesh = (ObjectContent.Mesh) object.content();
        return object.withContent(new ObjectContent.Mesh(mesh.mesh(), mesh.material(), mesh.localMatrix(),
                mesh.motion().withClip(clip)));
    }
}
