package com.bond.cache;

public class CacheStats {

    private final long hitCount;
    private final long missCount;
    private final long evictionCount;
    private final long loadSuccessCount;
    private final long loadFailureCount;
    private final int currentSize;

    public CacheStats(long hitCount, long missCount, long evictionCount,
                      long loadSuccessCount, long loadFailureCount, int currentSize) {
        this.hitCount = hitCount;
        this.missCount = missCount;
        this.evictionCount = evictionCount;
        this.loadSuccessCount = loadSuccessCount;
        this.loadFailureCount = loadFailureCount;
        this.currentSize = currentSize;
    }

    public long getHitCount()          { return hitCount; }
    public long getMissCount()         { return missCount; }
    public long getEvictionCount()     { return evictionCount; }
    public long getLoadSuccessCount()  { return loadSuccessCount; }
    public long getLoadFailureCount()  { return loadFailureCount; }
    public int  getCurrentSize()       { return currentSize; }

    public double getHitRate() {
        long total = hitCount + missCount;
        return total == 0 ? 0.0 : (double) hitCount / total;
    }

    @Override
    public String toString() {
        return String.format(
            "CacheStats{hits=%d, misses=%d, hitRate=%.2f%%, evictions=%d, loadSuccess=%d, loadFailure=%d, size=%d}",
            hitCount, missCount, getHitRate() * 100, evictionCount, loadSuccessCount, loadFailureCount, currentSize
        );
    }
}
