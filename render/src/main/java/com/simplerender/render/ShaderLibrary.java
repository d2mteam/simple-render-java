package com.simplerender.render;

import com.simplerender.render.gl.ShaderProgram;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads GLSL programs from {@code render/src/main/resources/shaders}.
 *
 * <p>GLSL has no includes of its own, so a line {@code #include "file.glsl"} is replaced by
 * the contents of that file.
 */
public final class ShaderLibrary {
    private static final Logger logger = LoggerFactory.getLogger(ShaderLibrary.class);
    private static final Pattern INCLUDE = Pattern.compile("(?m)^#include \"([^\"]+)\"\\s*$");

    public static final String DEFAULT_SCENE_SHADER = "pbr";

    /** Fragment shaders that can draw the scene. Each one is used with {@code mesh.vert}. */
    public static final List<String> SCENE_SHADERS = List.of(DEFAULT_SCENE_SHADER, "debug_mesh");

    private ShaderLibrary() {
    }

    /** Returns {@code name} if it is a known scene shader, otherwise the default one. */
    public static String resolveSceneShader(String name) {
        if (SCENE_SHADERS.contains(name)) {
            return name;
        }
        logger.warn("Unknown shader '{}', using '{}'", name, DEFAULT_SCENE_SHADER);
        return DEFAULT_SCENE_SHADER;
    }

    static ShaderProgram loadSceneShader(String name) {
        return load("mesh.vert", resolveSceneShader(name) + ".frag");
    }

    /** A program that runs {@code fragmentFile} for every pixel of a full-screen quad. */
    static ShaderProgram loadScreenShader(String fragmentFile) {
        return load("screen.vert", fragmentFile);
    }

    static ShaderProgram load(String vertexFile, String fragmentFile) {
        logger.info("Compiling shader {} + {}", vertexFile, fragmentFile);
        try {
            return new ShaderProgram(readSource(vertexFile), readSource(fragmentFile));
        } catch (IllegalStateException e) {
            throw new IllegalStateException(vertexFile + " + " + fragmentFile + ": " + e.getMessage(), e);
        }
    }

    /** Reads a shader file and replaces its {@code #include} lines. */
    static String readSource(String file) {
        Matcher includes = INCLUDE.matcher(readFile(file));
        return includes.replaceAll(match -> Matcher.quoteReplacement(readSource(match.group(1))));
    }

    private static String readFile(String file) {
        try (InputStream input = ShaderLibrary.class.getResourceAsStream("/shaders/" + file)) {
            if (input == null) {
                throw new IllegalStateException("Shader file not found: " + file);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read shader file: " + file, e);
        }
    }
}
