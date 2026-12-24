package com.simplerender.render;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/**
 * GPU copies of CPU objects: made when first asked for, deleted when they have not been asked for
 * during {@link #MAX_IDLE_FRAMES} frames, and made again if they are needed after all.
 *
 * <p>Keys are compared by identity. The editor makes a new texture or mesh for every change, so
 * without this the old ones would fill the GPU memory. If the copies take more than their budget,
 * even those that were only unused for a single frame are deleted.
 */
final class IdleCache<K, V> implements AutoCloseable {
    static final int MAX_IDLE_FRAMES = 120;

    private static final class Entry<V> {
        final V value;
        final long bytes;
        long lastUsedFrame;

        Entry(V value, long bytes, long frame) {
            this.value = value;
            this.bytes = bytes;
            this.lastUsedFrame = frame;
        }
    }

    private final Map<K, Entry<V>> entries = new IdentityHashMap<>();
    private final Function<K, V> create;
    private final Consumer<V> delete;
    private final ToLongFunction<V> size;
    private final long budgetBytes;
    private long totalBytes;
    private long frame;

    /** @param size bytes of GPU memory a value takes */
    IdleCache(Function<K, V> create, Consumer<V> delete, ToLongFunction<V> size, long budgetBytes) {
        this.create = create;
        this.delete = delete;
        this.size = size;
        this.budgetBytes = budgetBytes;
    }

    V get(K key) {
        return get(key, create);
    }

    /** As {@link #get(Object)}, but a missing value is made by {@code create} instead. */
    V get(K key, Function<K, V> create) {
        Entry<V> entry = entries.get(key);
        if (entry == null) {
            V value = create.apply(key);
            entry = new Entry<>(value, size.applyAsLong(value), frame);
            entries.put(key, entry);
            totalBytes += entry.bytes;
        }
        entry.lastUsedFrame = frame;
        return entry.value;
    }

    void endFrame() {
        long maxIdleFrames = totalBytes > budgetBytes ? 0 : MAX_IDLE_FRAMES;
        entries.values().removeIf(entry -> {
            boolean idle = frame - entry.lastUsedFrame > maxIdleFrames;
            if (idle) {
                delete.accept(entry.value);
                totalBytes -= entry.bytes;
            }
            return idle;
        });
        frame++;
    }

    int size() {
        return entries.size();
    }

    @Override
    public void close() {
        entries.values().forEach(entry -> delete.accept(entry.value));
        entries.clear();
        totalBytes = 0;
    }
}
