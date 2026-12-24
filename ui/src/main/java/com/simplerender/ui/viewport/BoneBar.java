package com.simplerender.ui.viewport;

import com.simplerender.animation.Bone;
import com.simplerender.math.Transform;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;

/** The buttons for bones: what is changed of them, the tools for that, and the name of the selected one. */
final class BoneBar extends CornerBar {
    private final BoneEditor editor;
    private final ToggleButton build;
    private final ToggleButton pose;
    private final Label selected = new Label();
    private final Node buildTools;
    private final Node poseTools;
    private final TextField name = new TextField();
    private final HBox nameRow = row(new Label("Name"), name);

    BoneBar(BoneEditor editor, Runnable extrude, Runnable focusView) {
        super(focusView);
        this.editor = editor;
        build = mode("Edit bones", "Change where the bones are at rest (Tab)", EditorMode.EDIT);
        pose = mode("Pose", "Turn the bones to bend what follows them (Ctrl+Tab)", EditorMode.POSE);
        buildTools = row(
                button("Extrude", "Let a new bone grow out of the selected joint (E)", extrude),
                button("Subdivide", "Cut the selected bones in the middle", editor::subdivide),
                button("Mirror", "Make the selected bones again on the other side of X = 0; the names get .L and .R",
                        editor::mirror),
                button("Delete", "Delete the selected bones (X)", editor::delete));
        poseTools = row(button("Clear pose", "Put the selected bones back as they rest, or without any, all of them",
                () -> editor.clear("Clear pose", old -> Transform.IDENTITY)));
        name.setPrefColumnCount(14);
        name.setOnAction(event -> rename());
        name.focusedProperty().addListener((observable, was, focused) -> {
            if (!focused) {
                rename();
            }
        });
        addRow(row(build, pose, selected));
        addRow(buildTools);
        addRow(poseTools);
        addRow(nameRow);
        refresh();
    }

    private ToggleButton mode(String text, String help, EditorMode mode) {
        return prepare(new ToggleButton(text), help, () -> {
            if (editor.mode() != mode) {
                editor.toggle(mode);
            }
            refresh(); // a click on the button that was already down has let it up
        });
    }

    private void rename() {
        if (editor.mode() != EditorMode.OBJECT && editor.single().isPresent()) {
            editor.rename(name.getText().strip());
            refresh();
        }
    }

    /** Call after anything changed in the editor. */
    void refresh() {
        node().setVisible(editor.mode() != EditorMode.OBJECT);
        if (node().isVisible()) {
            build.setSelected(editor.mode() == EditorMode.EDIT);
            pose.setSelected(editor.mode() == EditorMode.POSE);
            show(buildTools, editor.mode() == EditorMode.EDIT);
            show(poseTools, editor.mode() == EditorMode.POSE);
            selected.setText(editor.describeSelection());
            Optional<Bone> single = editor.single();
            show(nameRow, single.isPresent());
            single.ifPresent(bone -> name.setText(bone.name()));
        }
    }
}
