package com.bond.cache;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

public abstract class AbstractMiniCache<K, V> implements MiniCache<K, V> {

    // ===================================================================
    // Segment (abstract inner class — subclasses provide eviction strategy)
    // ===================================================================
    protected abstract static class Segment<K, V> {
        protected final ReentrantLock lock = new ReentrantLock();
        protected final int capacity;
        protected long defaultTtl = -1;

        protected Segment(int capacity) {
            this.capacity = capacity;
        }

        protected abstract CacheEntry<V> getEntry(K key);
        protected abstract CacheEntry<V> putEntry(K key, CacheEntry<V> entry);
        protected abstract CacheEntry<V> removeEntry(K key);
        protected abstract int segmentSize();
        protected abstract void segmentClear();
        protected abstract int evictIfNeeded();
        protected abstract int cleanExpired();
        protected abstract void recordAccess(K key);
    }

    // ===================================================================
    // Instance Fields
    // ===================================================================
    protected final int segmentCount;
    protected final List<Segment<K, V>> segments;
    protected final CacheLoader<K, V> loader;
    protected final long defaultTtlMillis;
    protected final ScheduledExecutorService cleanupExecutor;

    protected final LongAdder hitCount         = new LongAdder();
    protected final LongAdder missCount        = new LongAdder();
    protected final LongAdder evictionCount    = new LongAdder();
    protected final LongAdder loadSuccessCount = new LongAdder();
    protected final LongAdder loadFailureCount = new LongAdder();

    // ===================================================================
    // Constructor
    // ===================================================================
    protected AbstractMiniCache(CacheBuilder<K, V> builder) {
        this.segmentCount = builder.segmentCount;
        this.loader = builder.loader;
        this.defaultTtlMillis = builder.defaultTtlMillis;
        this.segments = new ArrayList<>(segmentCount);

        int baseCap = builder.maxSize / segmentCount;
        int remainder = builder.maxSize % segmentCount;

        for (int i = 0; i < segmentCount; i++) {
            int cap = baseCap + (i < remainder ? 1 : 0);
            Segment<K, V> seg = createSegment(cap);
            seg.defaultTtl = defaultTtlMillis;
            segments.add(seg);
        }

        if (builder.cleanupIntervalMs > 0) {
            this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "MiniCache-Cleanup");
                t.setDaemon(true);
                return t;
            });
            cleanupExecutor.scheduleAtFixedRate(
                this::cleanExpired,
                builder.cleanupIntervalMs,
                builder.cleanupIntervalMs,
                TimeUnit.MILLISECONDS
            );
        } else {
            this.cleanupExecutor = null;
        }
    }

    protected abstract Segment<K, V> createSegment(int capacity);

    // ===================================================================
    // Key routing: hash → segment index
    // ===================================================================
    protected int segmentFor(K key) {
        if (key == null) throw new NullPointerException("cache key must not be null");
        return (key.hashCode() & 0x7FFFFFFF) % segmentCount;
    }

    // ===================================================================
    // Public API
    // ===================================================================

    @Override
    public V get(K key) {
        int idx = segmentFor(key);
        Segment<K, V> seg = segments.get(idx);

        seg.lock.lock();
        try {
            CacheEntry<V> entry = seg.getEntry(key);
            if (entry != null && !entry.isExpired()) {
                seg.recordAccess(key);
                hitCount.increment();
                return entry.value;
            }
            if (entry != null) {
                seg.removeEntry(key);
                evictionCount.increment();
            }
        } finally {
            seg.lock.unlock();
        }

        missCount.increment();
        if (loader != null) {
            try {
                V value = loader.load(key);
                if (value != null) {
                    putInternal(key, value, defaultTtlMillis);
                    loadSuccessCount.increment();
                }
                return value;
            } catch (Exception e) {
                loadFailureCount.increment();
            }
        }
        return null;
    }

    @Override
    public void put(K key, V value) {
        putInternal(key, value, defaultTtlMillis);
    }

    @Override
    public void put(K key, V value, long ttl, TimeUnit unit) {
        putInternal(key, value, unit.toMillis(ttl));
    }

    private void putInternal(K key, V value, long ttlMillis) {
        long expireTime = ttlMillis > 0 ? System.currentTimeMillis() + ttlMillis : -1;
        CacheEntry<V> entry = new CacheEntry<>(value, expireTime);

        int idx = segmentFor(key);
        Segment<K, V> seg = segments.get(idx);

        seg.lock.lock();
        try {
            seg.putEntry(key, entry);
            int evicted = seg.evictIfNeeded();
            if (evicted > 0) evictionCount.add(evicted);
        } finally {
            seg.lock.unlock();
        }
    }

    @Override
    public V remove(K key) {
        int idx = segmentFor(key);
        Segment<K, V> seg = segments.get(idx);

        seg.lock.lock();
        try {
            CacheEntry<V> entry = seg.removeEntry(key);
            return entry != null ? entry.value : null;
        } finally {
            seg.lock.unlock();
        }
    }

    @Override
    public int size() {
        int total = 0;
        for (Segment<K, V> seg : segments) {
            seg.lock.lock();
            try {
                total += seg.segmentSize();
            } finally {
                seg.lock.unlock();
            }
        }
        return total;
    }

    @Override
    public void clear() {
        for (Segment<K, V> seg : segments) {
            seg.lock.lock();
            try {
                seg.segmentClear();
            } finally {
                seg.lock.unlock();
            }
        }
    }

    @Override
    public boolean containsKey(K key) {
        int idx = segmentFor(key);
        Segment<K, V> seg = segments.get(idx);

        seg.lock.lock();
        try {
            CacheEntry<V> entry = seg.getEntry(key);
            if (entry != null && !entry.isExpired()) {
                return true;
            }
            if (entry != null) {
                seg.removeEntry(key);
                evictionCount.increment();
            }
            return false;
        } finally {
            seg.lock.unlock();
        }
    }

    @Override
    public CacheStats getStats() {
        return new CacheStats(
            hitCount.sum(), missCount.sum(), evictionCount.sum(),
            loadSuccessCount.sum(), loadFailureCount.sum(), size()
        );
    }

    @Override
    public void shutdown() {
        if (cleanupExecutor != null) {
            cleanupExecutor.shutdown();
            try {
                if (!cleanupExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    cleanupExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                cleanupExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    // ===================================================================
    // Internal: scheduled expired entry cleanup
    // ===================================================================
    private void cleanExpired() {
        for (Segment<K, V> seg : segments) {
            seg.lock.lock();
            try {
                int removed = seg.cleanExpired();
                if (removed > 0) evictionCount.add(removed);
            } finally {
                seg.lock.unlock();
            }
        }
    }
}
