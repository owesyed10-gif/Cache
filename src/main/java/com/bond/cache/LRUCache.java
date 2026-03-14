package com.bond.cache;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public class LRUCache<K, V> extends AbstractMiniCache<K, V> {

    LRUCache(CacheBuilder<K, V> builder) {
        super(builder);
    }

    @Override
    protected Segment<K, V> createSegment(int capacity) {
        return new LruSegment<>(capacity);
    }

    // ===================================================================
    // LRU Segment: LinkedHashMap access-order + manual eviction
    // ===================================================================
    static class LruSegment<K, V> extends Segment<K, V> {

        private final LinkedHashMap<K, CacheEntry<V>> map;

        LruSegment(int capacity) {
            super(capacity);
            this.map = new LinkedHashMap<K, CacheEntry<V>>(16, 0.75f, true);
        }

        @Override
        protected CacheEntry<V> getEntry(K key) {
            return map.get(key);
        }

        @Override
        protected CacheEntry<V> putEntry(K key, CacheEntry<V> entry) {
            return map.put(key, entry);
        }

        @Override
        protected CacheEntry<V> removeEntry(K key) {
            return map.remove(key);
        }

        @Override
        protected int segmentSize() {
            return map.size();
        }

        @Override
        protected void segmentClear() {
            map.clear();
        }

        @Override
        protected void recordAccess(K key) {
            // LinkedHashMap access-order handles reordering on get()
        }

        @Override
        protected int evictIfNeeded() {
            int count = 0;
            while (map.size() > capacity) {
                Iterator<K> it = map.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                    count++;
                }
            }
            return count;
        }

        @Override
        protected int cleanExpired() {
            int count = 0;
            Iterator<Map.Entry<K, CacheEntry<V>>> it = map.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue().isExpired()) {
                    it.remove();
                    count++;
                }
            }
            return count;
        }
    }
}
