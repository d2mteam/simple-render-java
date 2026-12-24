package com.simplerender.app;

import com.simplerender.engine.EngineConfig;
import com.simplerender.scene.ViewMode;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Command-line options, see {@link Main}.
 *
 * @param modelPath   model to load at start-up, or {@code null}
 * @param projectPath project to open at start-up, or {@code null}
 * @param clip        name or number of the animation the model plays, or {@code null} for its first one
 * @param time        seconds on the animation clock at the start
 */
record LaunchOptions(EngineConfig engineConfig, Path modelPath, Path projectPath, String clip, double time) {
    private static final int DEFAULT_EXPORT_FRAMES = 120;
    private static final Logger logger = LoggerFactory.getLogger(LaunchOptions.class);

    static LaunchOptions parse(List<String> args) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            int equals = arg.indexOf('=');
            if (!arg.startsWith("--")) {
                logger.warn("Ignoring argument '{}'", arg);
            } else if (equals >= 0) {
                values.put(arg.substring(0, equals), arg.substring(equals + 1));
            } else if (i + 1 < args.size()) {
                values.put(arg, args.get(++i));
            } else {
                logger.warn("Missing value for '{}'", arg);
            }
        }

        EngineConfig config = EngineConfig.defaults();
        String view = values.remove("--view");
        if (isSet(view)) {
            config = config.withViewMode(viewMode(view.trim()));
        }
        String maxFrames = values.remove("--max-frames");
        if (isSet(maxFrames)) {
            config = config.withMaxFrames(Integer.parseInt(maxFrames.trim()));
        }
        String export = values.remove("--export");
        if (isSet(export)) {
            // The start scene needs a moment for particles to fill the air, so don't export the very first frame.
            config = config.withExportFile(Path.of(export));
            if (config.maxFrames() <= 0) {
                config = config.withMaxFrames(DEFAULT_EXPORT_FRAMES);
            }
        }
        String samples = values.remove("--samples");
        if (isSet(samples)) {
            if (config.exportFile() == null) {
                logger.warn("--samples only works together with --export");
            } else {
                config = config.withExportSamples(Math.max(Integer.parseInt(samples.trim()), 0));
            }
        }
        String model = values.remove("--model");
        String project = values.remove("--project");
        String clip = values.remove("--clip");
        String time = values.remove("--time");
        values.keySet().forEach(unknown -> logger.warn("Unknown option '{}'", unknown));
        return new LaunchOptions(config, isSet(model) ? Path.of(model) : null,
                isSet(project) ? Path.of(project) : null, isSet(clip) ? clip : null,
                isSet(time) ? Double.parseDouble(time.trim()) : 0);
    }

    private static ViewMode viewMode(String name) {
        for (ViewMode mode : ViewMode.values()) {
            if (mode.name().equalsIgnoreCase(name)) {
                return mode;
            }
        }
        logger.warn("Unknown view mode '{}', using '{}'", name, ViewMode.RENDERED);
        return ViewMode.RENDERED;
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }
}
