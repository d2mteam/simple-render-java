package com.simplerender.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.simplerender.importer.gltf.ProjectFile;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import com.simplerender.ui.AutosaveFiles.Leftover;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AutosaveFilesTest {
    @TempDir
    Path folder;

    @Test
    void onlyWhatACrashLeftBehindIsFound() throws Exception {
        Scene scene = new Scene();
        scene.add(SceneObject.empty("Kept", Transform.IDENTITY));
        Project project = new Project(scene.objects(), scene.environment(), scene.cameraPose(),
                new PostProcessSettings());
        AutosaveFiles running = new AutosaveFiles(folder, "running");
        running.write(project, null);
        AutosaveFiles started = new AutosaveFiles(folder, "started");
        assertEquals(List.of(), started.leftovers());

        // A crash lets go of the lock, but leaves the files.
        Files.copy(folder.resolve("running.srp"), folder.resolve("crashed.srp"));
        Files.writeString(folder.resolve("crashed.lock"), "/home/me/house.srp");
        Files.writeString(folder.resolve("crashed early.lock"), "");
        Leftover leftover = started.leftovers().getFirst();
        assertEquals(new Leftover(folder.resolve("crashed.srp"), Path.of("/home/me/house.srp")), leftover);
        assertEquals("Kept", ProjectFile.load(leftover.copy()).objects().getFirst().name());

        started.delete(leftover);
        running.clear();
        try (var files = Files.list(folder)) {
            assertEquals(0, files.count());
        }
    }
}
