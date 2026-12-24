package com.simplerender.engine;

import com.simplerender.render.Renderer;
import com.simplerender.render.ShaderLibrary;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneSnapshot;
import java.io.IOException;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The engine's public face: owns the scene and the render thread. The UI reaches the
 * renderer only through this class.
 *
 * <p><b>Threading model.</b> {@link #start} launches one render thread. That thread creates
 * the {@link Renderer} (and with it the OpenGL context) and runs the loop
 * <pre>
 *   apply requests ─► scene.update(input) ─► renderer.render(snapshot) ─► host.onFrame(pixels)
 * </pre>
 * Every other public method may be called from any thread:
 * <ul>
 *   <li>{@code request...} methods only record the latest wish; the render thread picks it
 *       up at the start of the next frame. No GL call ever happens on the caller's thread.</li>
 *   <li>{@link #capture} works the same way and returns a future.</li>
 *   <li>{@link #scene()} is thread-safe.</li>
 * </ul>
 */
public final class Engine {
    /** Largest width and height that {@link #capture} accepts; more than this is not safe on every GPU. */
    public static final int MAX_CAPTURE_SIZE = 8192;
    /** Size of the picture that {@link EngineConfig#exportFile()} asks for. */
    public static final int EXPORT_WIDTH = 1920;
    public static final int EXPORT_HEIGHT = 1080;

    private static final Logger logger = LoggerFactory.getLogger(Engine.class);

    private record Size(int width, int height) {
    }

    private record Capture(Size size, CompletableFuture<CapturedImage> result) {
    }

    private final EngineConfig config;
    private final Scene scene = new Scene();

    private final AtomicReference<String> requestedShader = new AtomicReference<>();
    private final AtomicReference<Size> requestedSize = new AtomicReference<>();
    private final AtomicReference<PostProcessSettings> requestedPostProcess = new AtomicReference<>();
    private final Queue<Capture> requestedCaptures = new ConcurrentLinkedQueue<>();
    private Size viewSize = new Size(1, 1); // render thread only

    private volatile CompletableFuture<?> frameCountStart = CompletableFuture.completedFuture(null);
    private volatile boolean running;
    private Thread renderThread;

    /** Creates the engine with an empty scene. Does not start rendering. */
    public Engine(EngineConfig config) {
        this.config = config;
    }

    // ---- Lifecycle --------------------------------------------------------------------------

    /** Starts the render thread. Frames and the stop notification go to {@code host}. */
    public synchronized void start(EngineHost host) {
        if (renderThread != null) {
            throw new IllegalStateException("Engine already started");
        }
        running = true;
        renderThread = new Thread(() -> runLoop(host), "render-thread");
        renderThread.start();
    }

    /** Asks the render loop to finish and waits (up to 5 s) for it to release the GPU. */
    public void stop() {
        running = false;
        Thread thread;
        synchronized (this) {
            thread = renderThread;
        }
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(TimeUnit.SECONDS.toMillis(5));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- Scene ------------------------------------------------------------------------------

    public Scene scene() {
        return scene;
    }

    /** Names accepted by {@link #requestShader}; the first one is the default. */
    public List<String> sceneShaders() {
        return ShaderLibrary.SCENE_SHADERS;
    }

    // ---- Requests from other threads --------------------------------------------------------

    /**
     * Frames rendered before {@code ready} completes do not count towards
     * {@link EngineConfig#maxFrames()}, so an export waits for work such as loading a model.
     */
    public void countFramesAfter(CompletableFuture<?> ready) {
        frameCountStart = ready;
    }

    public void requestShader(String shaderName) {
        requestedShader.set(shaderName);
    }

    public void requestResize(int width, int height) {
        requestedSize.set(new Size(width, height));
    }

    /** The engine stores a copy, so the caller may keep editing {@code settings}. */
    public void requestPostProcessSettings(PostProcessSettings settings) {
        requestedPostProcess.set(settings.copy());
    }

    /**
     * Renders one extra picture of the scene as it is now, at any size. The view does not show it
     * and the simulation does not advance.
     *
     * <p>The future completes on the render thread, so continue slow work (saving the picture)
     * with one of its {@code ...Async} methods. It fails if the engine is not running.
     *
     * @param width  1 to {@value #MAX_CAPTURE_SIZE} pixels, like {@code height}
     */
    public CompletableFuture<CapturedImage> capture(int width, int height) {
        if (Math.min(width, height) < 1 || Math.max(width, height) > MAX_CAPTURE_SIZE) {
            throw new IllegalArgumentException("Picture size " + width + " x " + height + " is not possible");
        }
        CompletableFuture<CapturedImage> result = new CompletableFuture<>();
        requestedCaptures.add(new Capture(new Size(width, height), result));
        if (!running) {
            cancelCaptures(); // the render thread is gone, or was never there
        }
        return result;
    }

    // ---- Render thread ----------------------------------------------------------------------

    private void runLoop(EngineHost host) {
        Throwable failure = null;
        try (Renderer renderer = new Renderer(config.shaderName())) {
            long frameBudgetNanos = config.targetFps() > 0 ? TimeUnit.SECONDS.toNanos(1) / config.targetFps() : 0;
            long previousFrameStart = System.nanoTime();
            int frameCount = 0;
            boolean finished = false;
            logger.info("Render loop started");
            while (running) {
                long frameStart = System.nanoTime();
                float deltaSeconds = (frameStart - previousFrameStart) / 1_000_000_000.0f;
                previousFrameStart = frameStart;

                applyRequests(renderer);
                scene.update(deltaSeconds, host.pollInput());
                SceneSnapshot snapshot = scene.snapshot();
                renderer.render(snapshot,
                        (pixels, width, height) -> host.onFrame(pixels, width, height, snapshot.camera()));
                if (!requestedCaptures.isEmpty()) {
                    renderCaptures(renderer, snapshot);
                    previousFrameStart = System.nanoTime(); // the simulation does not notice the pause
                }

                if (frameCountStart.isDone()) {
                    frameCount++;
                }
                if (config.maxFrames() > 0 && frameCount >= config.maxFrames()) {
                    logger.info("Rendered {} frames, stopping", frameCount);
                    finished = true;
                    break;
                }
                sleepUntil(frameStart + frameBudgetNanos);
            }
            if (finished && config.exportFile() != null) {
                export(renderer, scene.snapshot());
            }
        } catch (Throwable t) {
            failure = t;
            logger.error("Render loop failed", t);
        } finally {
            running = false;
            cancelCaptures();
            logger.info("Render loop stopped");
            host.engineStopped(failure);
        }
    }

    private void applyRequests(Renderer renderer) {
        Size size = requestedSize.getAndSet(null);
        if (size != null) {
            viewSize = size;
            renderer.resize(size.width(), size.height());
        }
        String shader = requestedShader.getAndSet(null);
        if (shader != null) {
            renderer.setSceneShader(shader);
        }
        PostProcessSettings postProcess = requestedPostProcess.getAndSet(null);
        if (postProcess != null) {
            renderer.setPostProcessSettings(postProcess);
        }
    }

    /** Renders the scene once more at {@link #EXPORT_WIDTH} x {@link #EXPORT_HEIGHT} and saves it. */
    private void export(Renderer renderer, SceneSnapshot snapshot) throws IOException {
        CompletableFuture<CapturedImage> picture = capture(EXPORT_WIDTH, EXPORT_HEIGHT);
        renderCaptures(renderer, snapshot);
        picture.join().savePng(config.exportFile());
        logger.info("Saved {}", config.exportFile());
    }

    private void renderCaptures(Renderer renderer, SceneSnapshot snapshot) {
        SceneSnapshot plain = snapshot.withoutEditOverlay();
        Capture capture;
        while ((capture = requestedCaptures.poll()) != null) {
            CompletableFuture<CapturedImage> result = capture.result();
            try {
                renderer.resize(capture.size().width(), capture.size().height());
                renderer.render(plain,
                        (pixels, width, height) -> result.complete(CapturedImage.copyOf(pixels, width, height)));
            } catch (RuntimeException | OutOfMemoryError e) {
                result.completeExceptionally(e); // too large, probably; the view goes on
            } finally {
                renderer.resize(viewSize.width(), viewSize.height());
            }
        }
    }

    private void cancelCaptures() {
        Capture capture;
        while ((capture = requestedCaptures.poll()) != null) {
            capture.result().completeExceptionally(new IllegalStateException("The engine is not running"));
        }
    }

    private void sleepUntil(long deadlineNanos) {
        long remaining = deadlineNanos - System.nanoTime();
        if (remaining <= 0) {
            return;
        }
        try {
            TimeUnit.NANOSECONDS.sleep(remaining);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }
}
