package com.bond.cache;

public class CacheEntry<V> {

    final V value;
    final long createTime;
    final long expireTime;

    public CacheEntry(V value, long expireTime) {
        this.value = value;
        this.createTime = System.currentTimeMillis();
        this.expireTime = expireTime;
    }

    public boolean isExpired() {
        return expireTime > 0 && System.currentTimeMillis() > expireTime;
    }

    public V getValue() {
        return value;
    }

    public long getCreateTime() {
        return createTime;
    }

    public long getExpireTime() {
        return expireTime;
    }
}
