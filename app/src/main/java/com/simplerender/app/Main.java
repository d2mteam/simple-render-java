package com.simplerender.app;

import javafx.application.Application;

/**
 * Program entry point.
 *
 * <p>Options (both {@code --key value} and {@code --key=value} work):
 * <pre>
 *   --project &lt;file.srp&gt; project to open at start-up
 *   --model &lt;file&gt;      model to load at start-up (.obj, .gltf, .glb); added to the project if both are given
 *   --view &lt;mode&gt;       wireframe | solid | material | rendered (if not given) | normals
 *   --max-frames &lt;n&gt;   quit after n frames (handy for smoke tests)
 *   --export &lt;file.png&gt; render the start scene, or the project, (1920 x 1080) after --max-frames frames
 *                       (120 if not given), save it as a PNG and quit
 *   --samples &lt;n&gt;       with --export: path trace the picture with n samples per pixel, for example 64
 *   --clip &lt;name|n&gt;     animation that the --model model plays, by name or number from 1 (the first if not given)
 *   --time &lt;seconds&gt;    where the animation clock starts, also for a project; with --export it stands still there
 *                       (at 0 if not given), without it a model given with --model plays
 * </pre>
 *
 * <p>This class deliberately does not extend {@link Application}: launching through a
 * plain main class avoids the "JavaFX runtime components are missing" check when JavaFX
 * is on the class path instead of the module path.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(SimpleRenderApp.class, args);
    }
}
