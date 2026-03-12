package com.bond.cache;

import java.util.concurrent.TimeUnit;

public interface MiniCache<K, V> {

    V get(K key);

    void put(K key, V value);

    void put(K key, V value, long ttl, TimeUnit unit);

    V remove(K key);

    int size();

    void clear();

    boolean containsKey(K key);

    CacheStats getStats();

    void shutdown();
}
