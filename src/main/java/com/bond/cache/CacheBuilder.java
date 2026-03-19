package com.bond.cache;

import java.util.concurrent.TimeUnit;

public class CacheBuilder<K, V> {

    int maxSize = 100;
    int segmentCount = 16;
    long defaultTtlMillis = -1;
    long cleanupIntervalMs = 5000;
    EvictionPolicy evictionPolicy = EvictionPolicy.LRU;
    CacheLoader<K, V> loader = null;

    private CacheBuilder() {}

    public static <K, V> CacheBuilder<K, V> newBuilder() {
        return new CacheBuilder<>();
    }

    public CacheBuilder<K, V> maxSize(int maxSize) {
        if (maxSize <= 0) throw new IllegalArgumentException("maxSize must be > 0");
        this.maxSize = maxSize;
        return this;
    }

    public CacheBuilder<K, V> segmentCount(int segmentCount) {
        if (segmentCount <= 0) throw new IllegalArgumentException("segmentCount must be > 0");
        this.segmentCount = Math.min(segmentCount, maxSize);
        return this;
    }

    public CacheBuilder<K, V> expireAfterWrite(long duration, TimeUnit unit) {
        this.defaultTtlMillis = unit.toMillis(duration);
        return this;
    }

    public CacheBuilder<K, V> cleanupInterval(long interval, TimeUnit unit) {
        this.cleanupIntervalMs = unit.toMillis(interval);
        return this;
    }

    public CacheBuilder<K, V> evictionPolicy(EvictionPolicy policy) {
        this.evictionPolicy = policy;
        return this;
    }

    public CacheBuilder<K, V> loader(CacheLoader<K, V> loader) {
        this.loader = loader;
        return this;
    }

    @SuppressWarnings("unchecked")
    public MiniCache<K, V> build() {
        if (segmentCount > maxSize) {
            segmentCount = maxSize;
        }
        if (evictionPolicy == EvictionPolicy.LRU) {
            return new LRUCache<>(this);
        } else {
            return new LFUCache<>(this);
        }
    }
}
