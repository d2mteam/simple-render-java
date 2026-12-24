package com.simplerender.engine;

import com.simplerender.render.ShaderLibrary;
import java.nio.file.Path;

/**
 * Start-up settings for the {@link Engine}.
 *
 * @param targetFps  frame rate cap; 0 or less renders as fast as possible
 * @param maxFrames  stop after this many frames; 0 or less runs until {@link Engine#stop()}
 * @param shaderName initial scene shader, one of {@link ShaderLibrary#SCENE_SHADERS}
 * @param exportFile if not {@code null}: save a {@value Engine#EXPORT_WIDTH} x {@value Engine#EXPORT_HEIGHT} PNG of
 *                   the scene when {@code maxFrames} have been rendered, just before stopping
 * @param exportSamples path trace the exported picture with this many samples per pixel; 0 draws it in real time
 */
public record EngineConfig(int targetFps, int maxFrames, String shaderName, Path exportFile, int exportSamples) {

    public static EngineConfig defaults() {
        return new EngineConfig(60, 0, ShaderLibrary.DEFAULT_SCENE_SHADER, null, 0);
    }

    public EngineConfig withShaderName(String shaderName) {
        return new EngineConfig(targetFps, maxFrames, shaderName, exportFile, exportSamples);
    }

    public EngineConfig withMaxFrames(int maxFrames) {
        return new EngineConfig(targetFps, maxFrames, shaderName, exportFile, exportSamples);
    }

    public EngineConfig withExportFile(Path exportFile) {
        return new EngineConfig(targetFps, maxFrames, shaderName, exportFile, exportSamples);
    }

    public EngineConfig withExportSamples(int exportSamples) {
        return new EngineConfig(targetFps, maxFrames, shaderName, exportFile, exportSamples);
    }
}
