package com.simplerender.ui;

import com.simplerender.importer.gltf.ProjectFile;
import com.simplerender.scene.Project;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The folder with copies of projects whose changes have not been saved. Each running editor has at most two files
 * there: the copy, and a lock that it holds as long as it runs, with the path of the project in it. A copy whose
 * lock nobody holds was left behind by a crash. All methods block; use them from one thread at a time.
 */
final class AutosaveFiles {
    private static final String COPY = ".srp";
    private static final String LOCK = ".lock";

    /**
     * A copy that nobody works on any more.
     *
     * @param original the file of the project, or {@code null} if it had none yet
     */
    record Leftover(Path copy, Path original) {
    }

    private final Path folder;
    private final String name; // of the files of this editor, without their extensions
    private FileChannel lock; // null while there are no such files

    /** @param name different for every editor that is started */
    AutosaveFiles(Path folder, String name) {
        this.folder = folder;
        this.name = name;
    }

    /** Where Linux programs keep such things. It outlives a restart of the computer. */
    static Path defaultFolder() {
        String state = System.getenv("XDG_STATE_HOME");
        Path base = state != null && !state.isBlank() ? Path.of(state)
                : Path.of(System.getProperty("user.home"), ".local", "state");
        return base.resolve("simple-render").resolve("autosave");
    }

    /** Writes the copy of this editor, or replaces it once the new one is complete. */
    void write(Project project, Path original) throws IOException {
        Files.createDirectories(folder);
        if (lock == null) {
            lock = FileChannel.open(folder.resolve(name + LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock.tryLock();
        }
        String path = original == null ? "" : original.toAbsolutePath().toString();
        lock.truncate(0);
        lock.write(ByteBuffer.wrap(path.getBytes(StandardCharsets.UTF_8)), 0);
        ProjectFile.save(project, folder.resolve(name + COPY));
    }

    /** Takes the files of this editor away. */
    void clear() throws IOException {
        if (lock != null) {
            delete(name);
            lock.close();
            lock = null;
        }
    }

    /** The copies that crashed editors have left behind, the latest first. */
    List<Leftover> leftovers() throws IOException {
        if (Files.notExists(folder)) {
            return List.of();
        }
        List<Path> locks;
        try (Stream<Path> files = Files.list(folder)) {
            locks = files.filter(file -> file.toString().endsWith(LOCK)).sorted(Comparator.reverseOrder()).toList();
        }
        List<Leftover> leftovers = new ArrayList<>();
        for (Path file : locks) {
            String other = file.getFileName().toString().replace(LOCK, "");
            if (other.equals(name) || isHeld(file)) {
                continue;
            }
            Path copy = folder.resolve(other + COPY);
            if (Files.exists(copy)) {
                String original = Files.readString(file);
                leftovers.add(new Leftover(copy, original.isEmpty() ? null : Path.of(original)));
            } else {
                delete(other); // it crashed before its first copy was complete
            }
        }
        return leftovers;
    }

    void delete(Leftover leftover) throws IOException {
        delete(leftover.copy().getFileName().toString().replace(COPY, ""));
    }

    private static boolean isHeld(Path lockFile) throws IOException {
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.WRITE);
                FileLock free = channel.tryLock()) {
            return free == null;
        } catch (OverlappingFileLockException e) { // by another editor in this program
            return true;
        }
    }

    /** Also what was being written when an editor crashed. */
    private void delete(String fileName) throws IOException {
        List<Path> own;
        try (Stream<Path> files = Files.list(folder)) {
            own = files.filter(file -> file.getFileName().toString().startsWith(fileName + ".")).toList();
        }
        for (Path file : own) {
            Files.deleteIfExists(file);
        }
    }
}
