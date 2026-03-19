package com.bond.cache;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class MiniCacheTest {

    private MiniCache<String, String> cache;
    private MiniCache<String, String> lfuCache;

    @Before
    public void setUp() {
        cache = CacheBuilder.<String, String>newBuilder()
                .maxSize(10)
                .segmentCount(4)
                .evictionPolicy(EvictionPolicy.LRU)
                .build();

        lfuCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(10)
                .segmentCount(4)
                .evictionPolicy(EvictionPolicy.LFU)
                .build();
    }

    @After
    public void tearDown() {
        if (cache != null) cache.shutdown();
        if (lfuCache != null) lfuCache.shutdown();
    }

    // ===================================================================
    // 1. Basic put / get
    // ===================================================================
    @Test
    public void testBasicPutAndGet() {
        cache.put("key1", "value1");
        assertEquals("value1", cache.get("key1"));
        assertEquals(1, cache.size());
    }

    @Test
    public void testPutOverride() {
        cache.put("key1", "value1");
        cache.put("key1", "value2");
        assertEquals("value2", cache.get("key1"));
        assertEquals(1, cache.size());
    }

    @Test
    public void testGetNonExistentKey() {
        assertNull(cache.get("nonexistent"));
        assertEquals(0, cache.size());
    }

    // ===================================================================
    // 2. ContainsKey / Remove / Clear / Size
    // ===================================================================
    @Test
    public void testContainsKey() {
        cache.put("k1", "v1");
        assertTrue(cache.containsKey("k1"));
        assertFalse(cache.containsKey("k2"));
    }

    @Test
    public void testRemove() {
        cache.put("k1", "v1");
        assertEquals("v1", cache.remove("k1"));
        assertNull(cache.get("k1"));
        assertEquals(0, cache.size());
    }

    @Test
    public void testClear() {
        for (int i = 0; i < 5; i++) {
            cache.put("k" + i, "v" + i);
        }
        assertEquals(5, cache.size());
        cache.clear();
        assertEquals(0, cache.size());
    }

    // ===================================================================
    // 3. LRU Eviction (single segment for deterministic ordering)
    // ===================================================================
    @Test
    public void testLruEviction() {
        MiniCache<String, String> lru = CacheBuilder.<String, String>newBuilder()
                .maxSize(10)
                .segmentCount(1)
                .build();

        for (int i = 0; i < 10; i++) {
            lru.put("k" + i, "v" + i);
        }
        assertEquals(10, lru.size());

        // Access first 5 to make them recently used
        for (int i = 0; i < 5; i++) {
            lru.get("k" + i);
        }

        // Insert 5 new entries — should evict k5~k9 (the least recently used)
        for (int i = 10; i < 15; i++) {
            lru.put("k" + i, "v" + i);
        }

        assertEquals(10, lru.size());

        // k0~k4 should still exist (recently accessed)
        for (int i = 0; i < 5; i++) {
            assertNotNull("k" + i + " should survive", lru.get("k" + i));
        }
        // k10~k14 exist (newly inserted)
        for (int i = 10; i < 15; i++) {
            assertNotNull("k" + i + " should exist", lru.get("k" + i));
        }

        lru.shutdown();
    }

    // ===================================================================
    // 4. LFU Eviction (single segment for deterministic ordering)
    // ===================================================================
    @Test
    public void testLfuEviction() {
        MiniCache<String, String> lfu = CacheBuilder.<String, String>newBuilder()
                .maxSize(10)
                .segmentCount(1)
                .evictionPolicy(EvictionPolicy.LFU)
                .build();

        for (int i = 0; i < 10; i++) {
            lfu.put("k" + i, "v" + i);
        }

        // Access k0 many times, k1 a few times, others 0
        for (int i = 0; i < 100; i++) lfu.get("k0");
        for (int i = 0; i < 10;  i++) lfu.get("k1");
        for (int i = 0; i < 5;   i++) lfu.get("k2");

        // Insert 3 new entries — should evict least frequently used
        for (int i = 20; i < 23; i++) {
            lfu.put("k" + i, "v" + i);
        }

        assertEquals(10, lfu.size());
        assertNotNull("k0 (100 accesses) should survive", lfu.get("k0"));
        assertNotNull("k1 (10 accesses) should survive", lfu.get("k1"));
        assertNotNull("k2 (5 accesses) should survive", lfu.get("k2"));

        lfu.shutdown();
    }

    // ===================================================================
    // 5. TTL Expiration (passive — checked on access)
    // ===================================================================
    @Test
    public void testTtlExpiration() throws InterruptedException {
        MiniCache<String, String> ttlCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(100)
                .expireAfterWrite(100, TimeUnit.MILLISECONDS)
                .build();

        ttlCache.put("k1", "v1");
        assertNotNull(ttlCache.get("k1"));

        Thread.sleep(200);
        assertNull("should expire after TTL", ttlCache.get("k1"));

        ttlCache.shutdown();
    }

    // ===================================================================
    // 6. Scheduled cleanup
    // ===================================================================
    @Test
    public void testScheduledCleanup() throws InterruptedException {
        MiniCache<String, String> ttlCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(100)
                .expireAfterWrite(200, TimeUnit.MILLISECONDS)
                .cleanupInterval(100, TimeUnit.MILLISECONDS)
                .build();

        for (int i = 0; i < 10; i++) {
            ttlCache.put("k" + i, "v" + i);
        }
        assertEquals(10, ttlCache.size());

        Thread.sleep(500);

        assertEquals("scheduled cleanup should remove expired entries", 0, ttlCache.size());

        ttlCache.shutdown();
    }

    // ===================================================================
    // 7. CacheLoader auto-fill
    // ===================================================================
    @Test
    public void testCacheLoader() {
        AtomicInteger loadCount = new AtomicInteger(0);

        MiniCache<String, String> loaderCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(100)
                .loader(key -> {
                    loadCount.incrementAndGet();
                    return "loaded_" + key;
                })
                .build();

        assertEquals("loaded_k1", loaderCache.get("k1"));
        assertEquals(1, loadCount.get());

        // Second get should hit cache, not reload
        assertEquals("loaded_k1", loaderCache.get("k1"));
        assertEquals(1, loadCount.get());

        loaderCache.shutdown();
    }

    @Test
    public void testCacheLoaderReturnsNull() {
        MiniCache<String, String> loaderCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(100)
                .loader(key -> null)
                .build();

        assertNull(loaderCache.get("k1"));
        assertEquals(0, loaderCache.size());

        loaderCache.shutdown();
    }

    // ===================================================================
    // 8. Statistics (single segment for deterministic hits/misses)
    // ===================================================================
    @Test
    public void testStats() {
        MiniCache<String, String> statCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(10)
                .segmentCount(1)
                .build();

        statCache.get("miss1");
        statCache.get("miss2");
        statCache.put("hit1", "v1");
        statCache.get("hit1");

        CacheStats stats = statCache.getStats();
        assertEquals(1, stats.getHitCount());
        assertEquals(2, stats.getMissCount());
        assertEquals(1.0 / 3.0, stats.getHitRate(), 0.01);

        statCache.shutdown();
    }

    @Test
    public void testEvictionStats() {
        MiniCache<String, String> statCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(5)
                .segmentCount(1)
                .build();

        for (int i = 0; i < 10; i++) {
            statCache.put("k" + i, "v" + i);
        }

        assertTrue("should have evictions", statCache.getStats().getEvictionCount() >= 5);

        statCache.shutdown();
    }

    // ===================================================================
    // 9. Concurrency
    // ===================================================================
    @Test
    public void testConcurrentReadWrite() throws InterruptedException {
        final int threadCount = 10;
        final int opsPerThread = 1000;
        final MiniCache<String, Integer> concurrentCache = CacheBuilder.<String, Integer>newBuilder()
                .maxSize(500)
                .segmentCount(16)
                .build();

        CountDownLatch latch = new CountDownLatch(threadCount);

        for (int t = 0; t < threadCount; t++) {
            final int tid = t;
            new Thread(() -> {
                for (int i = 0; i < opsPerThread; i++) {
                    String key = "t" + tid + "_k" + i;
                    concurrentCache.put(key, i);
                    Integer val = concurrentCache.get(key);
                }
                latch.countDown();
            }).start();
        }

        latch.await(10, TimeUnit.SECONDS);
        assertTrue(concurrentCache.size() > 0);

        concurrentCache.shutdown();
    }

    @Test
    public void testConcurrentWithCacheLoader() throws InterruptedException {
        final int threadCount = 8;
        final int opsPerThread = 500;
        final AtomicInteger loadCounter = new AtomicInteger(0);

        final MiniCache<Integer, String> loaderCache = CacheBuilder.<Integer, String>newBuilder()
                .maxSize(200)
                .segmentCount(8)
                .loader(key -> {
                    loadCounter.incrementAndGet();
                    return "value_" + key;
                })
                .build();

        CountDownLatch latch = new CountDownLatch(threadCount);

        for (int t = 0; t < threadCount; t++) {
            final int tid = t;
            new Thread(() -> {
                for (int i = 0; i < opsPerThread; i++) {
                    int key = tid * opsPerThread + i;
                    assertEquals("value_" + key, loaderCache.get(key));
                }
                latch.countDown();
            }).start();
        }

        latch.await(10, TimeUnit.SECONDS);
        assertTrue(loadCounter.get() > 0);

        loaderCache.shutdown();
    }

    // ===================================================================
    // 10. Build validation
    // ===================================================================
    @Test(expected = IllegalArgumentException.class)
    public void testInvalidMaxSize() {
        CacheBuilder.newBuilder().maxSize(0).build();
    }

    @Test
    public void testNullKeyThrows() {
        try {
            cache.get(null);
            fail("should throw NPE");
        } catch (NullPointerException e) {
            // expected
        }
    }

    // ===================================================================
    // 11. LFU specific: equal-frequency FIFO tie-breaking
    // ===================================================================
    @Test
    public void testLfuFifoTieBreak() {
        MiniCache<String, String> localLfu = CacheBuilder.<String, String>newBuilder()
                .maxSize(3)
                .segmentCount(1) // single segment to test exact ordering
                .evictionPolicy(EvictionPolicy.LFU)
                .build();

        localLfu.put("a", "va");
        localLfu.put("b", "vb");
        localLfu.put("c", "vc");

        // All have freq=1, "a" was inserted first → should be evicted first
        localLfu.put("d", "vd");

        assertNull("a should be evicted (oldest in freq=1 bucket)", localLfu.get("a"));
        assertNotNull(localLfu.get("b"));
        assertNotNull(localLfu.get("c"));
        assertNotNull(localLfu.get("d"));

        localLfu.shutdown();
    }

    // ===================================================================
    // 12. Segmented distribution
    // ===================================================================
    @Test
    public void testKeysDistributedAcrossSegments() {
        MiniCache<String, String> segCache = CacheBuilder.<String, String>newBuilder()
                .maxSize(1000)
                .segmentCount(8)
                .build();

        for (int i = 0; i < 100; i++) {
            segCache.put("key" + i, "val" + i);
        }

        assertEquals(100, segCache.size());

        for (int i = 0; i < 100; i++) {
            assertEquals("val" + i, segCache.get("key" + i));
        }

        segCache.shutdown();
    }
}
