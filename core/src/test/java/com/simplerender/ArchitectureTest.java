package com.simplerender;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Guards the layering inside {@code core}: {@code scene  ─►  animation  ─►  asset  ─►  math}, and
 * {@code scene  ─►  particle  ─►  math}. Dependencies between modules need no test, because Gradle does not
 * compile an import in the wrong direction.
 */
class ArchitectureTest {
    private static final Path SOURCES = Path.of("src/main/java");

    /** Package prefix -> import prefixes it must not use. */
    private static final Map<String, List<String>> FORBIDDEN_IMPORTS = Map.of(
            "com.simplerender.math", List.of("com.simplerender.asset", "com.simplerender.animation",
                    "com.simplerender.particle", "com.simplerender.scene"),
            "com.simplerender.asset", List.of("com.simplerender.animation", "com.simplerender.particle",
                    "com.simplerender.scene"),
            "com.simplerender.animation", List.of("com.simplerender.particle", "com.simplerender.scene"),
            "com.simplerender.particle", List.of("com.simplerender.asset", "com.simplerender.animation",
                    "com.simplerender.scene"));

    @Test
    void layersOnlyDependDownwards() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String pkg = SOURCES.relativize(file.getParent()).toString().replace('/', '.').replace('\\', '.');
                for (String line : Files.readAllLines(file)) {
                    if (!line.startsWith("import ")) {
                        continue;
                    }
                    String imported = line.substring("import ".length()).replace("static ", "").replace(";", "").trim();
                    FORBIDDEN_IMPORTS.forEach((layer, forbidden) -> {
                        if (pkg.equals(layer) || pkg.startsWith(layer + ".")) {
                            forbidden.stream()
                                    .filter(imported::startsWith)
                                    .forEach(f -> violations.add(file.getFileName() + " imports " + imported));
                        }
                    });
                    // java.awt.image is fine: it only decodes image files and opens no window.
                    boolean awt = imported.startsWith("java.awt.") && !imported.startsWith("java.awt.image.");
                    if (awt || imported.startsWith("javafx.") || imported.startsWith("javax.swing.")) {
                        violations.add(file.getFileName() + " imports UI toolkit " + imported);
                    }
                }
            }
        }
        assertEquals(List.of(), violations);
    }
}
