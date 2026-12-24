package com.simplerender.ui;

import com.simplerender.scene.Project;
import com.simplerender.ui.AutosaveFiles.Leftover;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.viewport.Viewport;
import com.simplerender.ui.widget.StatusBar;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

/**
 * Keeps a copy of the project every two minutes while there are unsaved changes, and offers it at the next start
 * if the program has crashed. The file of the project is never touched. Only for the JavaFX thread; the files are
 * written in the background.
 */
final class Autosave {
    private static final int SECONDS = 120;

    /** Work with files, which may fail. */
    private interface FileWork {
        void run() throws IOException;
    }

    private final Document document;
    private final ProjectFiles projects;
    private final Viewport viewport;
    private final StatusBar status;
    private final Executor executor;
    private final AutosaveFiles files = new AutosaveFiles(AutosaveFiles.defaultFolder(),
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").format(LocalDateTime.now()) + "_"
                    + ProcessHandle.current().pid());
    private CompletableFuture<Void> working = CompletableFuture.completedFuture(null); // one after the other
    private Object copied; // the state of the document in the copy; null if there is none
    private boolean running;

    Autosave(Document document, ProjectFiles projects, Viewport viewport, StatusBar status, Executor executor) {
        this.document = document;
        this.projects = projects;
        this.viewport = viewport;
        this.status = status;
        this.executor = executor;
    }

    /** Offers what a crash has left behind, and keeps copies from now on. */
    void start(Window owner) {
        running = true;
        document.addListener(() -> {
            if (copied != null && !document.isModified()) { // saved, or another project
                copied = null;
                work(files::clear);
            }
        });
        later();
        offerLeftovers(owner);
    }

    /** The program ends as it should: no copy is needed any more. */
    void stop() {
        if (running) {
            running = false;
            work(files::clear);
            working.join();
        }
    }

    // ---- Copies -----------------------------------------------------------------------------

    private void later() {
        CompletableFuture.delayedExecutor(SECONDS, TimeUnit.SECONDS, Platform::runLater).execute(() -> {
            if (running) {
                if (!viewport.isTransforming()) {
                    copy();
                }
                working.thenRun(this::later); // so that a slow disk is not always busy
            }
        });
    }

    /** Writes the project as it is now, if there are changes that neither a file nor the copy has. */
    void copy() {
        if (running && document.isModified() && document.state() != copied) {
            Project project = document.project(); // immutable: work can go on meanwhile
            Path original = projects.file();
            copied = document.state();
            work(() -> files.write(project, original));
        }
    }

    private void work(FileWork task) {
        working = working.thenRunAsync(() -> {
            try {
                task.run();
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Platform.runLater(() -> status.showError("Unsaved changes are not protected against a crash", e));
            }
        }, executor);
    }

    // ---- After a crash ----------------------------------------------------------------------

    private void offerLeftovers(Window owner) {
        List<Leftover> leftovers;
        try {
            leftovers = files.leftovers();
        } catch (IOException e) {
            status.showError("Could not look for unsaved changes", e);
            return;
        }
        ButtonType restore = new ButtonType("Restore", ButtonData.YES);
        ButtonType discard = new ButtonType("Discard", ButtonData.NO);
        for (Leftover leftover : leftovers) {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION, describe(leftover), restore, discard,
                    new ButtonType("Decide later", ButtonData.CANCEL_CLOSE));
            alert.initOwner(owner);
            alert.setTitle("Unsaved changes");
            alert.setHeaderText("Restore the changes to " + ProjectFiles.name(leftover.original()) + "?");
            ButtonType answer = alert.showAndWait().orElse(null);
            if (answer == restore) {
                projects.restore(leftover.copy(), leftover.original(), () -> {
                    copy();
                    work(() -> files.delete(leftover)); // this editor has its own copy now
                });
                return;
            } else if (answer != discard) {
                return;
            }
            work(() -> files.delete(leftover));
        }
    }

    private static String describe(Leftover leftover) {
        String text = "The program ended without saving them.";
        try {
            FileTime time = Files.getLastModifiedTime(leftover.copy());
            text += " This copy is from " + DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
                    .withZone(ZoneId.systemDefault()).format(time.toInstant()) + ".";
            Path original = leftover.original();
            if (original != null && Files.exists(original)
                    && Files.getLastModifiedTime(original).compareTo(time) > 0) {
                text += " The file itself was saved again after that.";
            }
        } catch (IOException e) {
            // then without the time
        }
        return text;
    }
}
