package com.simplerender.trace;

import com.simplerender.asset.HdrImage;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.SceneSnapshot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws a scene snapshot by path tracing on the CPU: the counterpart of the renderer's scene pass, with true soft
 * shadows, reflections, indirect light and refraction. The result is linear HDR colour, to be tone mapped like any
 * other picture. Particles are not in it.
 *
 * <p>The picture is made in tiles, on all processors but one or two, so that the computer stays usable. Every pixel
 * has its own random numbers, so the number of threads does not change it.
 */
public final class PathTracer {
    private static final Logger logger = LoggerFactory.getLogger(PathTracer.class);
    private static final int TILE = 32;

    private PathTracer() {
    }

    /**
     * Traces the picture and waits until it is done.
     *
     * @param progress  gets the part that is done, from 0 to 1, on the threads that trace
     * @param cancelled asked often; when it says yes, a {@link CancellationException} is thrown soon after
     * @return the picture, top row first
     */
    public static HdrImage render(SceneSnapshot snapshot, int width, int height, TraceSettings settings,
            DoubleConsumer progress, BooleanSupplier cancelled) {
        long start = System.nanoTime();
        TraceScene scene = new TraceScene(snapshot.meshes());
        TraceEnvironment environment = new TraceEnvironment(snapshot.environment());
        Lamps lamps = new Lamps(snapshot.lights());
        Emitters emitters = new Emitters(scene);
        check(cancelled);
        long built = System.nanoTime();

        Picture picture = new Picture(width, height, settings);
        CameraSnapshot camera = snapshot.camera();
        Vector3f right = camera.screenRight();
        Vector3f up = camera.screenUp();
        float tangent = (float) Math.tan(Math.toRadians(camera.fovDegrees()) / 2);
        float aspect = (float) width / height;
        float pixelAngle = 2 * tangent / height;

        int across = (width + TILE - 1) / TILE;
        List<Integer> tiles = new ArrayList<>(IntStream.range(0, across * ((height + TILE - 1) / TILE)).boxed()
                .toList());
        // Mixed, so that easy and hard parts of the picture take turns and the remaining time can be foreseen.
        Collections.shuffle(tiles, new Random(1));
        AtomicInteger next = new AtomicInteger();
        AtomicInteger done = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Runnable worker = () -> {
            SampleSequence random = new SampleSequence();
            PathSampler sampler = new PathSampler(scene, environment, lamps, emitters, right, pixelAngle, random);
            int index;
            while ((index = next.getAndIncrement()) < tiles.size() && failure.get() == null) {
                int tile = tiles.get(index);
                int left = tile % across * TILE;
                int top = tile / across * TILE;
                for (int y = top; y < Math.min(top + TILE, height); y++) {
                    for (int x = left; x < Math.min(left + TILE, width); x++) {
                        check(cancelled);
                        for (int sample = 0; sample < settings.samples(); sample++) {
                            random.start(y * width + x, sample);
                            float px = (x + random.first()) / width * 2 - 1;
                            float py = 1 - (y + random.second()) / height * 2;
                            Vector3f direction = camera.forward()
                                    .add(right.scale(px * tangent * aspect))
                                    .add(up.scale(py * tangent))
                                    .normalize();
                            float forward = direction.dot(camera.forward());
                            picture.add(y * width + x, sampler.trace(camera.position(), direction,
                                    camera.nearPlane() / forward, camera.farPlane() / forward));
                        }
                    }
                }
                int finished = done.incrementAndGet();
                synchronized (done) {
                    progress.accept((double) finished / tiles.size());
                }
            }
        };

        int processors = Runtime.getRuntime().availableProcessors();
        int count = Math.max(processors - (processors > 8 ? 2 : 1), 1);
        List<Thread> threads = IntStream.range(0, count).mapToObj(i -> {
            Thread thread = new Thread(worker, "path-tracer-" + i);
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.setUncaughtExceptionHandler((t, error) -> failure.compareAndSet(null, error));
            return thread;
        }).toList();
        threads.forEach(Thread::start);
        for (Thread thread : threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                failure.compareAndSet(null, new CancellationException());
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (failure.get() instanceof RuntimeException e) {
            throw e;
        } else if (failure.get() instanceof Error e) {
            throw e;
        }
        check(cancelled);
        long traced = System.nanoTime();
        HdrImage result = picture.finish();
        double seconds = (traced - built) * 1e-9;
        logger.info("Path traced {}x{} with {} samples: {} triangles ready in {} ms, {} s of tracing on {} threads "
                + "({} million samples/s)", width, height, settings.samples(), scene.size(),
                (built - start) / 1_000_000, String.format("%.1f", seconds), count,
                String.format("%.2f", (double) width * height * settings.samples() / seconds * 1e-6));
        return result;
    }

    private static void check(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException();
        }
    }
}
