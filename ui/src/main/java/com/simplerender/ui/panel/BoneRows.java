package com.simplerender.ui.panel;

import com.simplerender.animation.Binding;
import com.simplerender.animation.Bone;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.ui.edit.Document;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

/** The rows about bones: how to use an armature, and for a mesh that belongs to one, how it follows the bones. */
final class BoneRows {
    /** @param bone see {@link Binding#bone}, or {@code null} for a mesh that keeps its shape */
    private record Choice(Integer bone, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static final Choice NONE = new Choice(null, "No bones");
    private static final Choice ALL = new Choice(Binding.ALL_BONES, "All bones that are close");

    private BoneRows() {
    }

    /** For an object that is an armature itself. */
    static void addHelp(Form<SceneObject> object) {
        Form<SceneObject> rows = object.section("Armature", true);
        hint(rows, "Tab: change where the bones are. Ctrl+Tab: pose them.");
        hint(rows, "To let meshes follow the bones, drag them onto the armature in the list above, or select them, "
                + "then the armature, and press Ctrl+P.");
    }

    /** For a mesh that can follow the bones of an armature. */
    static void addTo(Form<SceneObject> object, Document document, List<Bone> bones) {
        Form<SceneObject> rows = object.section("Bones", true);
        List<Choice> choices = new ArrayList<>(List.of(ALL));
        bones.forEach(bone -> choices.add(new Choice(bone.id(), "Only " + bone.name())));
        choices.add(NONE);
        rows.choice("Follows", choices, value -> value.binding() == null ? NONE : choices.stream()
                .filter(choice -> choice.bone() != null && choice.bone() == value.binding().bone())
                .findFirst().orElse(ALL), (value, choice) -> choice.bone() != null
                        ? document.tree().bound(value, choice.bone())
                        : value.withContent(((ObjectContent.Mesh) value.content()).withBinding(null)));

        HBox buttons = new HBox(6,
                button(rows, "Renew weights", "Find out again which bones are close to the mesh, after one of them has "
                        + "been moved", value -> document.tree().bound(value, value.binding().bone())),
                button(rows, "Apply pose", "Make the present pose the shape of the mesh, which then follows no bones",
                        value -> document.tree().place(value).stillAt(0)));
        rows.add("", buttons, value -> { }).showIf(value -> value.binding() != null);
    }

    private static Button button(Form<SceneObject> rows, String name, String help, UnaryOperator<SceneObject> change) {
        Button button = new Button(name);
        button.setTooltip(new Tooltip(help));
        button.setOnAction(event -> {
            rows.set(change.apply(rows.value()));
            rows.done(name);
        });
        return button;
    }

    private static void hint(Form<SceneObject> rows, String text) {
        Label hint = new Label(text);
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        rows.node(hint, value -> { });
    }

    /** The bones that an object could follow if it is a mesh, without their places; otherwise none. */
    static List<Bone> bones(SceneTree tree, SceneObject object) {
        Optional<SceneObject> armature = object.content() instanceof ObjectContent.Mesh && object.motion() == null
                ? tree.armature(object) : Optional.empty();
        return armature.map(above -> ((ObjectContent.Bones) above.content()).armature().bones()).orElse(List.of());
    }
}
