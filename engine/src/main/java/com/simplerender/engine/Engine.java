package com.simplerender.engine;

import com.simplerender.asset.HdrImage;
import com.simplerender.render.FrameListener;
import com.simplerender.render.Renderer;
import com.simplerender.render.ShaderLibrary;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.trace.PathTracer;
import com.simplerender.trace.TraceSettings;
import java.io.IOException;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleConsumer;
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
 *   <li>{@link #trace} path traces on threads of its own; only the last steps run on the render thread.</li>
 *   <li>{@link #scene()} is thread-safe.</li>
 * </ul>
 */
public final class Engine {
    /** Largest width and height that {@link #capture} accepts; more than this is not safe on every GPU. */
    public static final int MAX_CAPTURE_SIZE = 8192;
    /** The most pixels that it accepts, twice as many as in 4K: many graphics chips use the computer's own memory. */
    public static final int MAX_CAPTURE_PIXELS = 1 << 24;
    /** Size of the picture that {@link EngineConfig#exportFile()} asks for. */
    public static final int EXPORT_WIDTH = 1920;
    public static final int EXPORT_HEIGHT = 1080;

    private static final Logger logger = LoggerFactory.getLogger(Engine.class);

    private record Size(int width, int height) {
    }

    /** @param traced the path traced colours of {@code scene}, or {@code null} to draw the scene as it is then */
    private record Capture(Size size, SceneSnapshot scene, HdrImage traced, CompletableFuture<CapturedImage> result) {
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
     * @param width  1 to {@value #MAX_CAPTURE_SIZE} pixels, like {@code height}; both together at most
     *               {@value #MAX_CAPTURE_PIXELS}
     * @throws IllegalArgumentException if the picture is too large, see {@link #checkPictureSize}
     */
    public CompletableFuture<CapturedImage> capture(int width, int height) {
        checkPictureSize(width, height);
        CompletableFuture<CapturedImage> result = new CompletableFuture<>();
        offer(new Capture(new Size(width, height), null, null, result));
        return result;
    }

    /**
     * Like {@link #capture}, but path traced, which takes from seconds to hours. The picture shows the scene as it is
     * now, however it changes meanwhile; the view goes on. Cancelling the future stops the work.
     *
     * @param progress gets the part of the tracing that is done, from 0 to 1, on threads of the tracer
     */
    public CompletableFuture<CapturedImage> trace(int width, int height, TraceSettings settings,
            DoubleConsumer progress) {
        checkPictureSize(width, height);
        SceneSnapshot snapshot = scene.snapshot().withoutEditOverlay();
        CompletableFuture<CapturedImage> result = new CompletableFuture<>();
        Thread thread = new Thread(() -> {
            try {
                HdrImage picture = PathTracer.render(snapshot, width, height, settings, progress,
                        () -> result.isDone() || !running);
                offer(new Capture(new Size(width, height), snapshot, picture, result));
            } catch (CancellationException e) {
                result.completeExceptionally(running ? e : new IllegalStateException("The engine is not running"));
            } catch (RuntimeException | OutOfMemoryError e) {
                result.completeExceptionally(e);
            }
        }, "path-tracer");
        thread.setDaemon(true);
        thread.start();
        return result;
    }

    /** Throws an {@link IllegalArgumentException} that says what is wrong if there cannot be such a picture. */
    public static void checkPictureSize(int width, int height) {
        if (Math.min(width, height) < 1 || Math.max(width, height) > MAX_CAPTURE_SIZE) {
            throw new IllegalArgumentException("Picture size " + width + " x " + height + " is not possible");
        }
        if ((long) width * height > MAX_CAPTURE_PIXELS) {
            throw new IllegalArgumentException(width + " x " + height + " are too many pixels; 5461 x 3072 or 4096 x "
                    + "4096 are the most");
        }
    }

    private void offer(Capture capture) {
        requestedCaptures.add(capture);
        if (!running) {
            cancelCaptures(); // the render thread is gone, or was never there
        }
    }

    // ---- Render thread ----------------------------------------------------------------------

    private void runLoop(EngineHost host) {
        Throwable failure = null;
        try (Renderer renderer = new Renderer(config.shaderName())) {
            long frameBudgetNanos = config.targetFps() > 0 ? TimeUnit.SECONDS.toNanos(1) / config.targetFps() : 0;
            long previousFrameStart = System.nanoTime();
            int frameCount = 0;
            boolean finished = false;
            CompletableFuture<CapturedImage> tracedExport = null;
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
                boolean enough = config.maxFrames() > 0 && frameCount >= config.maxFrames();
                if (enough && config.exportFile() != null && config.exportSamples() > 0) {
                    // The view goes on while the picture is traced.
                    if (tracedExport == null) {
                        tracedExport = traceExport();
                    }
                    enough = tracedExport.isDone();
                }
                if (enough) {
                    logger.info("Rendered {} frames, stopping", frameCount);
                    finished = true;
                    break;
                }
                sleepUntil(frameStart + frameBudgetNanos);
            }
            if (finished && config.exportFile() != null) {
                if (tracedExport == null) {
                    export(renderer, scene.snapshot());
                } else {
                    save(tracedExport.join());
                }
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
        save(picture.join());
    }

    private CompletableFuture<CapturedImage> traceExport() {
        AtomicInteger next = new AtomicInteger(10);
        return trace(EXPORT_WIDTH, EXPORT_HEIGHT, new TraceSettings(config.exportSamples(), true), progress -> {
            int percent = (int) (progress * 100);
            if (percent >= next.get()) {
                next.set(percent / 10 * 10 + 10);
                logger.info("Path tracing: {} %", percent);
            }
        });
    }

    private void save(CapturedImage picture) throws IOException {
        picture.savePng(config.exportFile());
        logger.info("Saved {}", config.exportFile());
    }

    private void renderCaptures(Renderer renderer, SceneSnapshot snapshot) {
        SceneSnapshot plain = snapshot.withoutEditOverlay();
        Capture capture;
        while ((capture = requestedCaptures.poll()) != null) {
            CompletableFuture<CapturedImage> result = capture.result();
            try {
                renderer.resize(capture.size().width(), capture.size().height());
                FrameListener keep =
                        (pixels, width, height) -> result.complete(CapturedImage.copyOf(pixels, width, height));
                if (result.isDone()) {
                    continue; // cancelled
                } else if (capture.traced() == null) {
                    renderer.render(plain, keep);
                } else {
                    renderer.renderTraced(capture.scene(), capture.traced(), keep);
                }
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
