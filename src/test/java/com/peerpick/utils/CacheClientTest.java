package com.peerpick.utils;

import cn.hutool.json.JSONUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

import static com.peerpick.utils.RedisConstants.CACHE_SHOP_KEY;
import static com.peerpick.utils.RedisConstants.CACHE_SHOPTYPE_KEY;
import static com.peerpick.utils.RedisConstants.LOCK_SHOP_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CacheClientTest {

    @Test
    void queryWithPassThroughRecordsShopHotspotKeyFrequency() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 13L)).thenReturn("{\"id\":13,\"name\":\"shop\"}");
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithPassThrough(
                CACHE_SHOP_KEY, 13L, ShopPayload.class, id -> null, 30L, TimeUnit.MINUTES
        );

        assertEquals(13L, result.getId());
        verify(hashOperations).increment(CacheClient.CACHE_HOTSPOT_METRICS_KEY, CACHE_SHOP_KEY + 13L, 1L);
    }

    @Test
    void queryWithPassThroughDoesNotRecordHotspotForNonShopPrefix() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOPTYPE_KEY + 1L)).thenReturn("{\"id\":1,\"name\":\"type\"}");
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithPassThrough(
                CACHE_SHOPTYPE_KEY, 1L, ShopPayload.class, id -> null, 30L, TimeUnit.MINUTES
        );

        assertEquals(1L, result.getId());
        verify(hashOperations, never()).increment(eq(CacheClient.CACHE_HOTSPOT_METRICS_KEY), any(), anyLong());
    }

    @Test
    void queryWithLogicalExpireRecordsShopHotspotKeyFrequency() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        RedisData redisData = new RedisData();
        redisData.setData(new ShopPayload(14L, "fresh"));
        redisData.setExpireTime(LocalDateTime.now().plusMinutes(1));
        when(valueOperations.get(CACHE_SHOP_KEY + 14L)).thenReturn(JSONUtil.toJsonStr(redisData));
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithLogicalExpire(
                CACHE_SHOP_KEY, 14L, ShopPayload.class, id -> null, 30L, TimeUnit.MINUTES
        );

        assertEquals(14L, result.getId());
        verify(hashOperations).increment(CacheClient.CACHE_HOTSPOT_METRICS_KEY, CACHE_SHOP_KEY + 14L, 1L);
    }

    @Test
    void queryWithPassThroughSwallowsHotspotMetricFailures() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 15L)).thenReturn("{\"id\":15,\"name\":\"shop\"}");
        when(hashOperations.increment(CacheClient.CACHE_HOTSPOT_METRICS_KEY, CACHE_SHOP_KEY + 15L, 1L))
                .thenThrow(new RuntimeException("metrics unavailable"));
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithPassThrough(
                CACHE_SHOP_KEY, 15L, ShopPayload.class, id -> null, 30L, TimeUnit.MINUTES
        );

        assertEquals(15L, result.getId());
        assertEquals("shop", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_HOTSPOT_METRICS_KEY, CACHE_SHOP_KEY + 15L, 1L);
    }

    @Test
    void queryWithPassThroughRecordsValueHitMetrics() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 1L)).thenReturn("{\"id\":1,\"name\":\"shop\"}");
        AtomicBoolean dbCalled = new AtomicBoolean(false);
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithPassThrough(
                CACHE_SHOP_KEY, 1L, ShopPayload.class, id -> {
                    dbCalled.set(true);
                    return null;
                }, 30L, TimeUnit.MINUTES
        );

        assertEquals(1L, result.getId());
        assertEquals("shop", result.getName());
        assertFalse(dbCalled.get());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:requests", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:hits", 1);
        verify(hashOperations, never()).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:nullHits", 1);
        verify(hashOperations, never()).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:misses", 1);
        verify(valueOperations, never()).set(eq(CACHE_SHOP_KEY + 1L), any(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void queryWithPassThroughRecordsNullPlaceholderHitMetrics() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 2L)).thenReturn("");
        AtomicBoolean dbCalled = new AtomicBoolean(false);
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithPassThrough(
                CACHE_SHOP_KEY, 2L, ShopPayload.class, id -> {
                    dbCalled.set(true);
                    return new ShopPayload(2L, "db");
                }, 30L, TimeUnit.MINUTES
        );

        assertNull(result);
        assertFalse(dbCalled.get());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:requests", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:hits", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:nullHits", 1);
        verify(hashOperations, never()).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:misses", 1);
    }

    @Test
    void queryWithPassThroughRecordsMissMetricsAndCachesDbValue() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 3L)).thenReturn(null);
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithPassThrough(
                CACHE_SHOP_KEY, 3L, ShopPayload.class, id -> new ShopPayload(3L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(3L, result.getId());
        assertEquals("db", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:requests", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:misses", 1);
        verify(hashOperations, never()).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:nullHits", 1);
        ArgumentCaptor<String> cachedValueCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(
                eq(CACHE_SHOP_KEY + 3L),
                cachedValueCaptor.capture(),
                eq(30L),
                eq(TimeUnit.MINUTES)
        );
        ShopPayload cachedPayload = JSONUtil.toBean(cachedValueCaptor.getValue(), ShopPayload.class);
        assertEquals(3L, cachedPayload.getId());
        assertEquals("db", cachedPayload.getName());
    }

    @Test
    void queryWithMutexRecordsValueHitMetrics() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 4L)).thenReturn("{\"id\":4,\"name\":\"cached\"}");
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 4L, ShopPayload.class, id -> new ShopPayload(4L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals("cached", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:requests", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:hits", 1);
        verify(hashOperations, never()).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:misses", 1);
    }

    @Test
    void queryWithMutexRecordsMissMetricsBeforeRebuild() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 5L)).thenReturn(null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 5L, "1", 10, TimeUnit.SECONDS)).thenReturn(true);
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(1_000_000L, 8_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 5L, ShopPayload.class, id -> new ShopPayload(5L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals("db", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:requests", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:misses", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuilds", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuildDurationMs", 7L);
        ArgumentCaptor<String> cachedValueCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(
                eq(CACHE_SHOP_KEY + 5L),
                cachedValueCaptor.capture(),
                eq(30L),
                eq(TimeUnit.MINUTES)
        );
        ShopPayload cachedPayload = JSONUtil.toBean(cachedValueCaptor.getValue(), ShopPayload.class);
        assertEquals(5L, cachedPayload.getId());
        assertEquals("db", cachedPayload.getName());
        verify(stringRedisTemplate).delete(LOCK_SHOP_KEY + 5L);
    }

    @Test
    void queryWithMutexRecordsLockWaitMetricAfterContention() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 9L)).thenReturn(null, null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 9L, "1", 10, TimeUnit.SECONDS)).thenReturn(false, true);
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(1_000_000L, 6_000_000L, 10_000_000L, 18_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 9L, ShopPayload.class, id -> new ShopPayload(9L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(9L, result.getId());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:lockWaitMs", 5L);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuildDurationMs", 8L);
        verify(valueOperations).set(eq(CACHE_SHOP_KEY + 9L), any(), eq(30L), eq(TimeUnit.MINUTES));
    }

    @Test
    void queryWithMutexDoesNotRecordLockWaitWithoutContention() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 10L)).thenReturn(null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 10L, "1", 10, TimeUnit.SECONDS)).thenReturn(true);
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(10_000_000L, 16_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 10L, ShopPayload.class, id -> new ShopPayload(10L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(10L, result.getId());
        verify(hashOperations, never()).increment(eq(CacheClient.CACHE_METRICS_KEY), eq("cache:shop:lockWaitMs"), anyLong());
    }

    @Test
    void queryWithLogicalExpireRecordsRebuildMetricsForStaleEntry() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        RedisData redisData = new RedisData();
        redisData.setData(new ShopPayload(6L, "stale"));
        redisData.setExpireTime(LocalDateTime.now().minusMinutes(1));
        when(valueOperations.get(CACHE_SHOP_KEY + 6L)).thenReturn(JSONUtil.toJsonStr(redisData));
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 6L, "1", 10, TimeUnit.SECONDS)).thenReturn(true);
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(10_000_000L, 15_000_000L)
        );

        ShopPayload result = cacheClient.queryWithLogicalExpire(
                CACHE_SHOP_KEY, 6L, ShopPayload.class, id -> new ShopPayload(6L, "fresh"), 30L, TimeUnit.MINUTES
        );

        assertEquals(6L, result.getId());
        assertEquals("stale", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuilds", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuildDurationMs", 5L);
        ArgumentCaptor<String> rebuildPayloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(CACHE_SHOP_KEY + 6L), rebuildPayloadCaptor.capture());
        RedisData rebuiltData = JSONUtil.toBean(rebuildPayloadCaptor.getValue(), RedisData.class);
        ShopPayload rebuiltPayload = JSONUtil.toBean(JSONUtil.parseObj(rebuiltData.getData()), ShopPayload.class);
        assertEquals(6L, rebuiltPayload.getId());
        assertEquals("fresh", rebuiltPayload.getName());
        verify(stringRedisTemplate).delete(LOCK_SHOP_KEY + 6L);
    }

    @Test
    void queryWithMutexSwallowsLockWaitMetricFailures() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 11L)).thenReturn(null, null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 11L, "1", 10, TimeUnit.SECONDS)).thenReturn(false, true);
        when(hashOperations.increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:lockWaitMs", 5L))
                .thenThrow(new RuntimeException("metrics unavailable"));
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(1_000_000L, 6_000_000L, 10_000_000L, 18_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 11L, ShopPayload.class, id -> new ShopPayload(11L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(11L, result.getId());
        assertEquals("db", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:lockWaitMs", 5L);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuildDurationMs", 8L);
        verify(valueOperations).set(eq(CACHE_SHOP_KEY + 11L), any(), eq(30L), eq(TimeUnit.MINUTES));
    }

    @Test
    void queryWithMutexSwallowsRebuildMetricFailures() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 7L)).thenReturn(null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 7L, "1", 10, TimeUnit.SECONDS)).thenReturn(true);
        when(hashOperations.increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuilds", 1L))
                .thenThrow(new RuntimeException("metrics unavailable"));
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(20_000_000L, 24_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 7L, ShopPayload.class, id -> new ShopPayload(7L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(7L, result.getId());
        assertEquals("db", result.getName());
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuilds", 1);
        verify(hashOperations).increment(CacheClient.CACHE_METRICS_KEY, "cache:shop:rebuildDurationMs", 4L);
        verify(valueOperations).set(eq(CACHE_SHOP_KEY + 7L), any(), eq(30L), eq(TimeUnit.MINUTES));
        verify(stringRedisTemplate).delete(LOCK_SHOP_KEY + 7L);
    }

    @Test
    void queryWithMutexRecordsNonNegativeLockWaitWhenTimeMovesBackwards() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 12L)).thenReturn(null, null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 12L, "1", 10, TimeUnit.SECONDS)).thenReturn(false, true);
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(30_000_000L, 25_000_000L, 20_000_000L, 15_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 12L, ShopPayload.class, id -> new ShopPayload(12L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(12L, result.getId());
        verify(hashOperations).increment(eq(CacheClient.CACHE_METRICS_KEY), eq("cache:shop:lockWaitMs"), longThat(value -> value >= 0L));
    }

    @Test
    void queryWithMutexRecordsNonNegativeDurationWhenTimeMovesBackwards() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(valueOperations.get(CACHE_SHOP_KEY + 8L)).thenReturn(null);
        when(valueOperations.setIfAbsent(LOCK_SHOP_KEY + 8L, "1", 10, TimeUnit.SECONDS)).thenReturn(true);
        CacheClient cacheClient = new CacheClient(
                stringRedisTemplate,
                Runnable::run,
                new SequenceLongSupplier(30_000_000L, 25_000_000L)
        );

        ShopPayload result = cacheClient.queryWithMutex(
                CACHE_SHOP_KEY, 8L, ShopPayload.class, id -> new ShopPayload(8L, "db"), 30L, TimeUnit.MINUTES
        );

        assertEquals(8L, result.getId());
        verify(hashOperations).increment(eq(CacheClient.CACHE_METRICS_KEY), eq("cache:shop:rebuildDurationMs"), longThat(value -> value >= 0L));
    }

    private static class SequenceLongSupplier implements LongSupplier {
        private final long[] values;
        private final AtomicInteger index = new AtomicInteger();

        private SequenceLongSupplier(long... values) {
            this.values = values;
        }

        @Override
        public long getAsLong() {
            int currentIndex = index.getAndUpdate(existing -> Math.min(existing + 1, values.length - 1));
            return values[currentIndex];
        }
    }

    private static class ShopPayload {
        private Long id;
        private String name;

        public ShopPayload() {
        }

        private ShopPayload(Long id, String name) {
            this.id = id;
            this.name = name;
        }

        public Long getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public void setName(String name) {
            this.name = name;
        }
    }
}
