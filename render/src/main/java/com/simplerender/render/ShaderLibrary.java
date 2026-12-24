package com.simplerender.render;

import com.simplerender.render.gl.ShaderProgram;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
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

    private ShaderLibrary() {
    }

    /** The shader that draws meshes with their material in the light of the scene. */
    static ShaderProgram loadSceneShader() {
        return loadSceneShader(null);
    }

    /** A faster one, for materials that {@link MaterialBinder#isSimple}. */
    static ShaderProgram loadSimpleSceneShader() {
        return loadSceneShader("#define SIMPLE_MATERIAL\n" + readFile("material.glsl"));
    }

    /** One for transmissive materials, which also shows what is behind them. */
    static ShaderProgram loadGlassSceneShader() {
        return loadSceneShader("#define TRANSMISSION\n" + readFile("material.glsl"));
    }

    /** @param materialSource see {@link #load(String, String, String)} */
    static ShaderProgram loadSceneShader(String materialSource) {
        return load("mesh.vert", "pbr.frag", materialSource);
    }

    /** A program that runs {@code fragmentFile} for every pixel of a full-screen quad. */
    static ShaderProgram loadScreenShader(String fragmentFile) {
        return load("screen.vert", fragmentFile);
    }

    static ShaderProgram load(String vertexFile, String fragmentFile) {
        return load(vertexFile, fragmentFile, null);
    }

    /** As {@link #load(String, String)}, with {@code materialSource} in place of {@code material.glsl} if given. */
    static ShaderProgram load(String vertexFile, String fragmentFile, String materialSource) {
        logger.info("Compiling shader {} + {}", vertexFile, fragmentFile);
        try {
            return new ShaderProgram(readSource(vertexFile, null), readSource(fragmentFile, materialSource));
        } catch (IllegalStateException e) {
            throw new IllegalStateException(vertexFile + " + " + fragmentFile + ": " + e.getMessage(), e);
        }
    }

    /** Reads a shader file and replaces its {@code #include} lines. */
    static String readSource(String file) {
        return readSource(file, null);
    }

    /**
     * As {@link #readSource(String)}; {@code materialSource}, if given, is the text of {@code material.glsl}.
     * A file is included only once, so files may include what they need without clashing.
     */
    private static String readSource(String file, String materialSource) {
        return expand(readFile(file), new HashSet<>(), materialSource);
    }

    private static String expand(String source, Set<String> included, String materialSource) {
        return INCLUDE.matcher(source).replaceAll(match -> {
            String name = match.group(1);
            if (!included.add(name)) {
                return "";
            }
            String text = name.equals("material.glsl") && materialSource != null ? materialSource : readFile(name);
            return Matcher.quoteReplacement(expand(text, included, materialSource));
        });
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
