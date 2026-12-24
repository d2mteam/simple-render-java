package com.simplerender.ui;

import com.simplerender.importer.gltf.ProjectFile;
import com.simplerender.scene.DefaultScene;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneTree;
import com.simplerender.ui.edit.Document;
import com.simplerender.ui.viewport.Viewport;
import com.simplerender.ui.widget.SaveDialog;
import com.simplerender.ui.widget.StatusBar;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/**
 * The "File" menu: new, open and save projects. It knows the file of the project, shows it in the window title,
 * and asks before unsaved changes would be lost. Only for the JavaFX thread.
 */
final class ProjectFiles {
    private static final String EXTENSION = ".srp";
    private static final KeyCombination NEW = new KeyCodeCombination(KeyCode.N, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCombination OPEN = new KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCombination SAVE = new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCombination SAVE_AS = new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN,
            KeyCombination.SHIFT_DOWN);

    private final Document document;
    private final Viewport viewport;
    private final StatusBar status;
    private final Executor executor;
    private final MenuButton menu;
    private Stage stage;
    private Path file; // null until the project was opened from or saved to a file
    private int opening; // counts, so that only what was asked for last is opened
    private boolean asking; // whether something already waits for an answer or for a save
    private CompletableFuture<Void> writing = CompletableFuture.completedFuture(null); // in the background
    private CompletableFuture<Boolean> saving = CompletableFuture.completedFuture(true); // and reported

    ProjectFiles(Document document, Viewport viewport, StatusBar status, Executor executor) {
        this.document = document;
        this.viewport = viewport;
        this.status = status;
        this.executor = executor;
        menu = new MenuButton("File");
        menu.getItems().addAll(item("New", NEW, this::newProject), item("Open…", OPEN, this::chooseAndOpen),
                item("Save", SAVE, this::save), item("Save as…", SAVE_AS, this::saveAs));
    }

    MenuButton menu() {
        return menu;
    }

    /** Keeps the title of the window up to date, and asks before it is closed. */
    void attach(Stage stage) {
        this.stage = stage;
        document.addListener(this::showTitle);
        showTitle();
        stage.setOnCloseRequest(event -> {
            event.consume();
            unlessUnsaved(stage::close);
        });
    }

    static boolean isShortcut(KeyEvent event) {
        return NEW.match(event) || OPEN.match(event) || SAVE.match(event) || SAVE_AS.match(event);
    }

    /** Runs what belongs to a key for which {@link #isShortcut} holds. */
    void shortcut(KeyEvent event) {
        menu.getItems().stream().filter(item -> item.getAccelerator().match(event)).forEach(MenuItem::fire);
    }

    /** Waits until a save that is still going on has written its file. */
    void finishWriting() {
        writing.exceptionally(error -> null).join();
    }

    // ---- Commands ---------------------------------------------------------------------------

    void newProject() {
        opening++;
        unlessUnsaved(() -> {
            Scene start = new Scene();
            DefaultScene.setUp(start, true);
            replace(new Project(start.objects(), start.environment(), start.cameraPose(), new PostProcessSettings()),
                    null);
            status.show("New project");
        });
    }

    private void chooseAndOpen() {
        FileChooser chooser = chooser("Open project");
        File chosen = chooser.showOpenDialog(stage);
        if (chosen != null) {
            open(chosen.toPath());
        }
    }

    /**
     * Reads a project in the background and puts it in the place of the present one; if that has unsaved changes by
     * then, the user is asked first. The future completes on the JavaFX thread once this is done, or has failed.
     */
    CompletableFuture<Void> open(Path path) {
        return load(path, name(path), project -> {
            replace(project, path);
            status.show("Opened " + name(path));
        });
    }

    /**
     * Like {@link #open} for a copy of a project that was never saved, see {@link Autosave}.
     *
     * @param original the file of the project, or {@code null}
     * @param then     runs when the project is there
     */
    void restore(Path copy, Path original, Runnable then) {
        load(copy, "the copy of " + name(original), project -> {
            replace(project, original);
            document.markUnsaved();
            status.show("Restored the changes to " + name(original) + ". Save to keep them");
            then.run();
        });
    }

    private CompletableFuture<Void> load(Path path, String name, Consumer<Project> then) {
        status.show("Opening " + name + "…");
        int number = ++opening;
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletableFuture.supplyAsync(() -> {
            try {
                Project project = ProjectFile.load(path);
                // Bends what is bound to posed bones: the first time takes a moment, which is not lost in here.
                new SceneTree(project.objects()).placed().forEach(object -> object.shownAt(0));
                return project;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, executor).whenComplete((project, error) -> Platform.runLater(() -> {
            try {
                if (number != opening) {
                    return;
                }
                if (error != null) {
                    status.showError("Could not open " + name, reason(error));
                } else {
                    unlessUnsaved(() -> then.accept(project));
                }
            } finally {
                done.complete(null);
            }
        }));
        return done;
    }

    /** Saves to the file of the project; without one, asks for it. The result tells whether it worked. */
    CompletableFuture<Boolean> save() {
        return file != null ? save(file) : saveAs();
    }

    private CompletableFuture<Boolean> saveAs() {
        FileChooser chooser = chooser("Save project");
        chooser.setInitialFileName(file != null ? file.getFileName().toString() : "scene" + EXTENSION);
        if (file != null) {
            chooser.setInitialDirectory(file.toAbsolutePath().getParent().toFile());
        }
        Optional<Path> chosen = SaveDialog.show(chooser, stage, EXTENSION);
        if (chosen.isEmpty()) {
            status.show("Not saved");
            return CompletableFuture.completedFuture(false);
        }
        return save(chosen.get());
    }

    /**
     * Saves in the background; work can go on meanwhile, as what is saved is immutable. The future completes on the
     * JavaFX thread and tells whether it worked.
     */
    CompletableFuture<Boolean> save(Path path) {
        viewport.focusView(); // a text field takes over what was typed when it loses the focus
        document.commit("Edit");
        Project project = document.project();
        Object state = document.state();
        String name = path.getFileName().toString();
        status.show("Saving " + name + "…");
        // One after the other: two saves must not write the same file at once.
        writing = writing.exceptionally(error -> null).thenRunAsync(() -> {
            try {
                ProjectFile.save(project, path);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, executor);
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        saving = done;
        writing.whenComplete((nothing, error) -> Platform.runLater(() -> {
            if (error != null) {
                status.showError("Could not save " + name, reason(error));
            } else {
                file = path;
                document.markSaved(state);
                status.show("Saved " + path);
            }
            done.complete(error == null);
        }));
        return done;
    }

    // ---- Unsaved changes --------------------------------------------------------------------

    /** Runs {@code then}, which discards the project, unless the user wants to keep unsaved changes. */
    void unlessUnsaved(Runnable then) {
        if (asking) {
            return;
        }
        viewport.releaseAll(); // ends a transformation
        viewport.focusView();
        if (!saving.isDone()) {
            asking = true;
            status.show("Waiting for the save to finish…");
            saving.thenAccept(saved -> {
                asking = false;
                if (saved) {
                    unlessUnsaved(then);
                }
            });
            return;
        }
        document.commit("Edit");
        if (!document.isModified()) {
            then.run();
            return;
        }
        ButtonType save = new ButtonType("Save", ButtonData.YES);
        ButtonType discard = new ButtonType("Don't save", ButtonData.NO);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "They are lost if you don't save them.",
                save, discard, ButtonType.CANCEL);
        alert.initOwner(stage);
        alert.setTitle("Unsaved changes");
        alert.setHeaderText("Save the changes to " + name(file) + "?");
        asking = true;
        ButtonType answer = alert.showAndWait().orElse(ButtonType.CANCEL);
        asking = false;
        if (answer == discard) {
            then.run();
        } else if (answer == save) {
            save().thenAccept(saved -> {
                if (saved) {
                    unlessUnsaved(then); // asks again if something was changed while saving
                }
            });
        }
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private void replace(Project project, Path from) {
        file = from; // first: the title is updated while the document changes
        document.scene().setPlaying(false); // a project opens with its animations standing at the start
        document.scene().setAnimationTime(0);
        document.replaceAll(project);
    }

    /** The file of the project, or {@code null} if it has none yet. */
    Path file() {
        return file;
    }

    /** What the user calls a project by its file, which may be {@code null}. */
    static String name(Path file) {
        return file != null ? file.getFileName().toString() : "Untitled";
    }

    private void showTitle() {
        stage.setTitle(name(file) + (document.isModified() ? "*" : "") + " - Simple Render");
    }

    /** What went wrong in the background, without the wrappers around it. */
    private static Throwable reason(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException || cause instanceof UncheckedIOException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static FileChooser chooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Simple Render project", "*" + EXTENSION));
        return chooser;
    }

    private static MenuItem item(String text, KeyCombination keys, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setAccelerator(keys); // shown in the menu; Shortcuts handles the key before it gets here
        item.setOnAction(event -> action.run());
        return item;
    }
}
