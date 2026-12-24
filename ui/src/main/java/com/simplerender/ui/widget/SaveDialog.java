package com.simplerender.ui.widget;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** Asks where to save a file, and sees to it that the name has the right extension. */
public final class SaveDialog {
    private SaveDialog() {
    }

    /**
     * Shows a file chooser that is ready but for that.
     *
     * @param extension for example {@code ".png"}; added to a name without it
     * @return nothing if the user changed their mind
     */
    public static Optional<Path> show(FileChooser chooser, Window owner, String extension) {
        File file = chooser.showSaveDialog(owner);
        if (file == null || file.getName().toLowerCase(Locale.ROOT).endsWith(extension)) {
            return Optional.ofNullable(file).map(File::toPath);
        }
        Path path = file.toPath().resolveSibling(file.getName() + extension);
        // The system only asked about the name that was typed.
        return Files.notExists(path) || mayReplace(path, owner) ? Optional.of(path) : Optional.empty();
    }

    private static boolean mayReplace(Path path, Window owner) {
        ButtonType replace = new ButtonType("Replace", ButtonData.OK_DONE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "What is in it now will be lost.", replace,
                ButtonType.CANCEL);
        alert.initOwner(owner);
        alert.setTitle("File exists");
        alert.setHeaderText("Replace " + path.getFileName() + "?");
        return alert.showAndWait().filter(answer -> answer == replace).isPresent();
    }
}
