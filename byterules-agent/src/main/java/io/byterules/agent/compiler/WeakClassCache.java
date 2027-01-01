package io.byterules.agent.compiler;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Lock-free, wait-free, zero-allocation-on-hit concurrent cache keyed by weak {@link Class}
 * identity references.
 *
 * <p>Uses an immutable {@code volatile} open-addressed snapshot array ({@link WeakEntry}[]) so
 * steady-state lookups perform zero heap allocations and acquire no locks. Updates (executed only
 * once per newly encountered {@link Class}) synchronize on a private write lock, drain cleared
 * entries from the {@link ReferenceQueue}, and publish a rebuilt snapshot array.
 *
 * <p>Intentionally avoids {@link java.lang.ClassValue} so retired registries and handler
 * {@link ClassLoader}s are never strongly pinned to target {@link Class} instances.
 */
final class WeakClassCache<V> {

    private static final int INITIAL_CAPACITY = 16;
    private static final int MAX_TRACKED_CLASSES = 4096;

    private final Supplier<V> valueFactory;
    private final ReferenceQueue<Class<?>> queue = new ReferenceQueue<Class<?>>();
    private final Object writeLock = new Object();
    private volatile WeakEntry<V>[] table;
    private int size;

    WeakClassCache(Supplier<V> valueFactory) {
        this.valueFactory = Objects.requireNonNull(valueFactory, "valueFactory must not be null");
        this.table = createTable(INITIAL_CAPACITY);
        this.size = 0;
    }

    /**
     * Performs a lock-free, zero-allocation identity lookup for {@code targetClass}.
     *
     * @param targetClass the class key (must not be {@code null})
     * @return the cached value, or {@code null} on a miss
     */
    V get(Class<?> targetClass) {
        WeakEntry<V>[] snapshot = this.table;
        int mask = snapshot.length - 1;
        int hash = mixHash(System.identityHashCode(targetClass));
        int idx = hash & mask;
        for (int probes = 0; probes < snapshot.length; probes++) {
            WeakEntry<V> entry = snapshot[idx];
            if (entry == null) {
                return null;
            }
            if (entry.hash == hash && entry.get() == targetClass) {
                return entry.value;
            }
            idx = (idx + 1) & mask;
        }
        return null;
    }

    /**
     * Returns the existing value for {@code targetClass} without locking or allocating, or creates
     * and publishes a new entry under {@link #writeLock}.
     *
     * @param targetClass the class key (must not be {@code null})
     * @return the existing or newly created value (never {@code null})
     */
    V getOrCreate(Class<?> targetClass) {
        V existing = get(targetClass);
        if (existing != null) {
            return existing;
        }
        synchronized (writeLock) {
            existing = get(targetClass);
            if (existing != null) {
                return existing;
            }
            drainReferenceQueue();
            WeakEntry<V>[] current = this.table;
            List<WeakEntry<V>> liveEntries = new ArrayList<WeakEntry<V>>(size + 1);
            for (WeakEntry<V> entry : current) {
                if (entry != null && entry.get() != null) {
                    liveEntries.add(entry);
                }
            }
            if (liveEntries.size() >= MAX_TRACKED_CLASSES) {
                liveEntries.clear();
            }

            int newCapacity = chooseCapacity(liveEntries.size() + 1, current.length);
            WeakEntry<V>[] nextTable = createTable(newCapacity);
            int mask = newCapacity - 1;
            for (WeakEntry<V> live : liveEntries) {
                insertInto(nextTable, mask, live);
            }

            int hash = mixHash(System.identityHashCode(targetClass));
            V created = Objects.requireNonNull(valueFactory.get(), "valueFactory returned null");
            WeakEntry<V> newEntry = new WeakEntry<V>(targetClass, queue, hash, created);
            insertInto(nextTable, mask, newEntry);

            this.size = liveEntries.size() + 1;
            this.table = nextTable;
            return created;
        }
    }

    int liveEntryCount() {
        WeakEntry<V>[] snapshot = this.table;
        int count = 0;
        for (WeakEntry<V> entry : snapshot) {
            if (entry != null && entry.get() != null) {
                count++;
            }
        }
        return count;
    }

    int tableSlotCount() {
        WeakEntry<V>[] snapshot = this.table;
        int count = 0;
        for (WeakEntry<V> entry : snapshot) {
            if (entry != null) {
                count++;
            }
        }
        return count;
    }

    private void drainReferenceQueue() {
        Reference<? extends Class<?>> ref = queue.poll();
        while (ref != null) {
            ref = queue.poll();
        }
    }

    private static int chooseCapacity(int requiredEntries, int currentCapacity) {
        int capacity = INITIAL_CAPACITY;
        while (requiredEntries * 2 > capacity) {
            capacity = capacity << 1;
        }
        if (capacity < currentCapacity && requiredEntries * 4 > currentCapacity) {
            return currentCapacity;
        }
        return capacity;
    }

    private static <V> void insertInto(WeakEntry<V>[] target, int mask, WeakEntry<V> entry) {
        int idx = entry.hash & mask;
        while (target[idx] != null) {
            idx = (idx + 1) & mask;
        }
        target[idx] = entry;
    }

    private static int mixHash(int h) {
        h ^= (h >>> 16);
        return h;
    }

    @SuppressWarnings("unchecked")
    private static <V> WeakEntry<V>[] createTable(int capacity) {
        return (WeakEntry<V>[]) new WeakEntry[capacity];
    }

    private static final class WeakEntry<V> extends WeakReference<Class<?>> {
        final int hash;
        final V value;

        WeakEntry(Class<?> referent, ReferenceQueue<Class<?>> queue, int hash, V value) {
            super(referent, queue);
            this.hash = hash;
            this.value = value;
        }
    }
}
