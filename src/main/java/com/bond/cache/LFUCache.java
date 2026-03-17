package com.bond.cache;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;

public class LFUCache<K, V> extends AbstractMiniCache<K, V> {

    LFUCache(CacheBuilder<K, V> builder) {
        super(builder);
    }

    @Override
    protected Segment<K, V> createSegment(int capacity) {
        return new LfuSegment<>(capacity);
    }

    // ===================================================================
    // LFU Segment: frequency map + LinkedHashSet per frequency bucket
    // O(1) eviction with FIFO tie-breaking within same frequency
    // ===================================================================
    static class LfuSegment<K, V> extends Segment<K, V> {

        private final HashMap<K, CacheEntry<V>> cache;
        private final HashMap<K, Long>         keyFreq;
        private final HashMap<Long, LinkedHashSet<K>> freqKeys;
        private long minFreq;

        LfuSegment(int capacity) {
            super(capacity);
            this.cache = new HashMap<>();
            this.keyFreq = new HashMap<>();
            this.freqKeys = new HashMap<>();
            this.minFreq = 0;
        }

        @Override
        protected CacheEntry<V> getEntry(K key) {
            return cache.get(key);
        }

        @Override
        protected void recordAccess(K key) {
            Long freq = keyFreq.get(key);
            if (freq == null) return;
            long newFreq = freq + 1;

            LinkedHashSet<K> oldSet = freqKeys.get(freq);
            if (oldSet != null) {
                oldSet.remove(key);
                if (oldSet.isEmpty()) {
                    freqKeys.remove(freq);
                    if (minFreq == freq) minFreq++;
                }
            }

            keyFreq.put(key, newFreq);
            LinkedHashSet<K> newSet = freqKeys.get(newFreq);
            if (newSet == null) {
                newSet = new LinkedHashSet<>();
                freqKeys.put(newFreq, newSet);
            }
            newSet.add(key);
        }

        @Override
        protected CacheEntry<V> putEntry(K key, CacheEntry<V> entry) {
            CacheEntry<V> old = cache.put(key, entry);
            if (old == null) {
                keyFreq.put(key, 1L);
                LinkedHashSet<K> set = freqKeys.get(1L);
                if (set == null) {
                    set = new LinkedHashSet<>();
                    freqKeys.put(1L, set);
                }
                set.add(key);
                minFreq = 1;
            }
            return old;
        }

        @Override
        protected CacheEntry<V> removeEntry(K key) {
            CacheEntry<V> entry = cache.remove(key);
            if (entry != null) {
                Long freq = keyFreq.remove(key);
                if (freq != null) {
                    LinkedHashSet<K> set = freqKeys.get(freq);
                    if (set != null) {
                        set.remove(key);
                        if (set.isEmpty()) freqKeys.remove(freq);
                    }
                }
            }
            return entry;
        }

        @Override
        protected int segmentSize() {
            return cache.size();
        }

        @Override
        protected void segmentClear() {
            cache.clear();
            keyFreq.clear();
            freqKeys.clear();
            minFreq = 0;
        }

        @Override
        protected int evictIfNeeded() {
            if (cache.size() <= capacity) return 0;

            while (minFreq < Long.MAX_VALUE) {
                LinkedHashSet<K> set = freqKeys.get(minFreq);
                if (set != null && !set.isEmpty()) {
                    Iterator<K> it = set.iterator();
                    K evictKey = it.next();
                    it.remove();
                    if (set.isEmpty()) freqKeys.remove(minFreq);
                    cache.remove(evictKey);
                    keyFreq.remove(evictKey);
                    return 1;
                }
                minFreq++;
            }

            // fallback: recompute minFreq from scratch
            minFreq = Long.MAX_VALUE;
            for (Long f : freqKeys.keySet()) {
                if (f < minFreq) minFreq = f;
            }
            if (minFreq < Long.MAX_VALUE) {
                LinkedHashSet<K> set = freqKeys.get(minFreq);
                if (set != null && !set.isEmpty()) {
                    Iterator<K> it = set.iterator();
                    K evictKey = it.next();
                    it.remove();
                    if (set.isEmpty()) freqKeys.remove(minFreq);
                    cache.remove(evictKey);
                    keyFreq.remove(evictKey);
                    return 1;
                }
            }
            return 0;
        }

        @Override
        protected int cleanExpired() {
            int count = 0;
            Iterator<Map.Entry<K, CacheEntry<V>>> it = cache.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<K, CacheEntry<V>> e = it.next();
                if (e.getValue().isExpired()) {
                    K key = e.getKey();
                    Long freq = keyFreq.remove(key);
                    if (freq != null) {
                        LinkedHashSet<K> set = freqKeys.get(freq);
                        if (set != null) {
                            set.remove(key);
                            if (set.isEmpty()) freqKeys.remove(freq);
                        }
                    }
                    it.remove();
                    count++;
                }
            }
            return count;
        }
    }
}
