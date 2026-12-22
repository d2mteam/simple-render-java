package com.simplerender.ui.widget;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;

/**
 * Runs slow work off the JavaFX thread, one job at a time, and only for the newest request.
 *
 * <p>While a job runs, newer requests replace each other; when it ends, only the last one starts.
 * So dragging a slider that regenerates a texture never builds a queue, and the picture always ends
 * on the latest value. Results and errors are handed over on the JavaFX thread; those of an older
 * request are dropped.
 */
public final class LatestRunner {
    private record Job<T>(long number, Callable<T> work, Consumer<T> onResult) {
    }

    private final Executor executor;
    private final Consumer<Throwable> onError;

    private final Object lock = new Object();
    private Job<?> waiting;      // the newest request that has not started (guarded by lock)
    private boolean working;     // a worker is running or about to start     (guarded by lock)
    private long newest;         // number of the newest request              (guarded by lock)
    private long delivered;      // number of the request whose end was reported (JavaFX thread)
    private Runnable afterNewest; // JavaFX thread

    /** @param onError gets every failure, on the JavaFX thread */
    public LatestRunner(Executor executor, Consumer<Throwable> onError) {
        this.executor = executor;
        this.onError = onError;
    }

    /** Starts {@code work} soon. Call on the JavaFX thread. */
    public <T> void submit(Callable<T> work, Consumer<T> onResult) {
        boolean start;
        synchronized (lock) {
            waiting = new Job<>(++newest, work, onResult);
            start = !working;
            working = true;
        }
        if (start) {
            executor.execute(this::workLoop);
        }
    }

    /** Runs {@code action} on the JavaFX thread once the newest request has been handed over, maybe at once. */
    public void afterNewest(Runnable action) {
        long target;
        synchronized (lock) {
            target = newest;
        }
        if (delivered == target) {
            action.run();
        } else {
            afterNewest = action;
        }
    }

    public boolean isIdle() {
        synchronized (lock) {
            return delivered == newest;
        }
    }

    private void workLoop() {
        while (true) {
            Job<?> job;
            synchronized (lock) {
                job = waiting;
                waiting = null;
                if (job == null) {
                    working = false;
                    return;
                }
            }
            run(job);
        }
    }

    private <T> void run(Job<T> job) {
        T result = null;
        Throwable failure = null;
        try {
            result = job.work().call();
        } catch (Exception | OutOfMemoryError e) {
            failure = e;
        }
        T finalResult = result;
        Throwable finalFailure = failure;
        Platform.runLater(() -> deliver(job, finalResult, finalFailure));
    }

    private <T> void deliver(Job<T> job, T result, Throwable failure) {
        boolean isNewest;
        synchronized (lock) {
            isNewest = job.number() == newest;
        }
        if (!isNewest) {
            return;
        }
        delivered = job.number();
        if (failure != null) {
            onError.accept(failure);
        } else {
            job.onResult().accept(result);
        }
        Runnable action = afterNewest;
        afterNewest = null;
        if (action != null) {
            action.run();
        }
    }
}
