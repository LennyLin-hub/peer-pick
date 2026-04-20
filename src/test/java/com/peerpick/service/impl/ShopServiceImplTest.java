package com.peerpick.service.impl;

import cn.hutool.json.JSONUtil;
import com.peerpick.dto.Result;
import com.peerpick.entity.Shop;
import com.peerpick.utils.CacheClient;
import com.peerpick.utils.RedisData;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.peerpick.utils.RedisConstants.CACHE_SHOP_KEY;
import static com.peerpick.utils.RedisConstants.SHOP_BLOOM_FILTER_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class ShopServiceImplTest {

    @Test
    void queryByIdReturnsLogicalExpireHitWhenCacheContainsShop() {
        Shop shop = new Shop();
        shop.setId(10L);
        shop.setName("cached");
        QueryServiceFixture fixture = createQueryService(shop);
        when(fixture.cacheClient.queryWithLogicalExpire(
                anyString(), eq(10L), eq(Shop.class), any(), eq(30L), eq(TimeUnit.MINUTES)
        )).thenReturn(shop);

        Result result = fixture.service.queryById(10L);

        assertTrue(result.getSuccess());
        Shop payload = (Shop) result.getData();
        assertEquals(10L, payload.getId());
        assertEquals("cached", payload.getName());
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "requests", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "hits", 1L);
        verify(fixture.hashOperations, never()).increment("metrics:shop:queryById", "misses", 1L);
    }

    @Test
    void queryByIdSeedsLogicalExpireCacheOnColdMiss() {
        Shop shop = new Shop();
        shop.setId(11L);
        shop.setName("fresh");
        QueryServiceFixture fixture = createQueryService(shop);

        Result result = fixture.service.queryById(11L);

        assertTrue(result.getSuccess());
        Shop payload = (Shop) result.getData();
        assertEquals(11L, payload.getId());
        assertEquals("fresh", payload.getName());
        verify(fixture.cacheClient).setWithLogicalExpire(eq(CACHE_SHOP_KEY + 11L), eq(shop), eq(30L), eq(TimeUnit.MINUTES));
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "requests", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "misses", 1L);
        verify(fixture.hashOperations, never()).increment("metrics:shop:queryById", "hits", 1L);
    }

    @Test
    void queryByIdReturnsFailureWhenShopMissing() {
        QueryServiceFixture fixture = createQueryService(null);

        Result result = fixture.service.queryById(12L);

        assertFalse(result.getSuccess());
        verify(fixture.cacheClient, never()).setWithLogicalExpire(anyString(), any(), eq(30L), eq(TimeUnit.MINUTES));
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "requests", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "misses", 1L);
        verify(fixture.hashOperations, never()).increment("metrics:shop:queryById", "hits", 1L);
    }

    @Test
    void queryByIdRejectsWhenBloomFilterSaysIdDoesNotExist() {
        QueryServiceFixture fixture = createQueryService(null, false);

        Result result = fixture.service.queryById(99L);

        assertFalse(result.getSuccess());
        verify(fixture.cacheClient, never()).queryWithLogicalExpire(anyString(), any(), any(), any(), any(), any());
        verify(fixture.hashOperations, never()).increment(anyString(), anyString(), anyLong());
    }

    @Test
    void queryByIdUsesLocalCacheOnRepeatedHit() {
        Shop shop = new Shop();
        shop.setId(13L);
        shop.setName("local");
        QueryServiceFixture fixture = createQueryService(shop);
        when(fixture.cacheClient.queryWithLogicalExpire(
                anyString(), eq(13L), eq(Shop.class), any(), eq(30L), eq(TimeUnit.MINUTES)
        )).thenReturn(null);

        Result first = fixture.service.queryById(13L);
        Result second = fixture.service.queryById(13L);

        assertTrue(first.getSuccess());
        assertTrue(second.getSuccess());
        assertEquals(1, fixture.service.getLoadCount());
        verify(fixture.cacheClient).queryWithLogicalExpire(
                anyString(), eq(13L), eq(Shop.class), any(), eq(30L), eq(TimeUnit.MINUTES)
        );
        verify(fixture.hashOperations, times(2)).increment("metrics:shop:queryById", "requests", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "hits", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "misses", 1L);
    }

    @Test
    void queryByIdUsesLocalNegativeCacheForRepeatedMissingShop() {
        QueryServiceFixture fixture = createQueryService(null);
        when(fixture.cacheClient.queryWithLogicalExpire(
                anyString(), eq(14L), eq(Shop.class), any(), eq(30L), eq(TimeUnit.MINUTES)
        )).thenReturn(null);

        Result first = fixture.service.queryById(14L);
        Result second = fixture.service.queryById(14L);

        assertFalse(first.getSuccess());
        assertFalse(second.getSuccess());
        assertEquals(1, fixture.service.getLoadCount());
        verify(fixture.cacheClient).queryWithLogicalExpire(
                anyString(), eq(14L), eq(Shop.class), any(), eq(30L), eq(TimeUnit.MINUTES)
        );
        verify(fixture.hashOperations, times(2)).increment("metrics:shop:queryById", "requests", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "hits", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:queryById", "misses", 1L);
    }

    @Test
    void saveShop2RedisWritesLogicalExpirePayloadWhenShopExists() {
        Fixture fixture = createPreheatFixture(new Shop().setId(1L).setName("coffee"));

        fixture.service.saveShop2Redis(1L, 30L);

        RedisData redisData = captureRedisData(fixture.valueOperations, 1L);
        Shop cachedShop = JSONUtil.toBean(JSONUtil.parseObj(redisData.getData()), Shop.class);
        assertEquals(1L, cachedShop.getId());
        assertEquals("coffee", cachedShop.getName());
        assertNotNull(redisData.getExpireTime());
        verify(fixture.hashOperations).increment("metrics:shop:preheat", "attempts", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:preheat", "success", 1L);
        verify(fixture.hashOperations, never()).increment("metrics:shop:preheat", "misses", 1L);
    }

    @Test
    void saveShop2RedisSkipsRedisWriteWhenShopDoesNotExist() {
        Fixture fixture = createPreheatFixture(null);

        fixture.service.saveShop2Redis(2L, 30L);

        verify(fixture.valueOperations, never()).set(eq(CACHE_SHOP_KEY + 2L), anyString());
        verify(fixture.hashOperations).increment("metrics:shop:preheat", "attempts", 1L);
        verify(fixture.hashOperations).increment("metrics:shop:preheat", "misses", 1L);
        verify(fixture.hashOperations, never()).increment("metrics:shop:preheat", "success", 1L);
    }

    @Test
    void saveShop2RedisUsesProvidedExpireSeconds() {
        Fixture fixture = createPreheatFixture(new Shop().setId(3L).setName("bakery"));
        LocalDateTime before = LocalDateTime.now();

        fixture.service.saveShop2Redis(3L, 90L);

        LocalDateTime after = LocalDateTime.now();
        RedisData redisData = captureRedisData(fixture.valueOperations, 3L);
        assertFalse(redisData.getExpireTime().isBefore(before.plusSeconds(89L)));
        assertFalse(redisData.getExpireTime().isAfter(after.plusSeconds(91L)));
    }

    @Test
    void saveAddsShopIdToBloomFilter() {
        SaveFixture fixture = createSaveFixture();
        Shop shop = new Shop().setId(21L).setName("new-shop");

        boolean saved = fixture.service.save(shop);

        assertTrue(saved);
        verify(fixture.valueOperations, times(3)).setBit(eq(SHOP_BLOOM_FILTER_KEY), anyLong(), eq(true));
    }

    private TestShopServiceImpl createService(Shop shop, ValueOperations<String, String> valueOperations) {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);
        TestShopServiceImpl service = new TestShopServiceImpl(shop);
        ReflectionTestUtils.setField(service, "cacheClient", cacheClient);
        return service;
    }

    private QueryServiceFixture createQueryService(Shop shop) {
        return createQueryService(shop, true);
    }

    private QueryServiceFixture createQueryService(Shop shop, boolean bloomHit) {
        CacheClient cacheClient = mock(CacheClient.class);
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.getBit(eq(SHOP_BLOOM_FILTER_KEY), anyLong())).thenReturn(bloomHit);
        TestShopServiceImpl service = new TestShopServiceImpl(shop);
        ReflectionTestUtils.setField(service, "cacheClient", cacheClient);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        return new QueryServiceFixture(service, cacheClient, hashOperations, valueOperations);
    }

    private Fixture createPreheatFixture(Shop shop) {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        CacheClient cacheClient = new CacheClient(stringRedisTemplate);
        TestShopServiceImpl service = new TestShopServiceImpl(shop);
        ReflectionTestUtils.setField(service, "cacheClient", cacheClient);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        return new Fixture(service, valueOperations, hashOperations);
    }

    private SaveFixture createSaveFixture() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        TestShopServiceImpl service = new TestShopServiceImpl(null) {
            @Override
            protected boolean persistShop(Shop entity) {
                return true;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        return new SaveFixture(service, valueOperations);
    }

    private RedisData captureRedisData(ValueOperations<String, String> valueOperations, Long shopId) {
        ArgumentCaptor<String> cachedValueCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(CACHE_SHOP_KEY + shopId), cachedValueCaptor.capture());
        return JSONUtil.toBean(cachedValueCaptor.getValue(), RedisData.class);
    }

    private static class TestShopServiceImpl extends ShopServiceImpl {
        private final Shop shop;
        private final AtomicInteger loadCount = new AtomicInteger();

        private TestShopServiceImpl(Shop shop) {
            this.shop = shop;
        }

        @Override
        protected Shop loadShopById(Long id) {
            loadCount.incrementAndGet();
            return shop;
        }

        private int getLoadCount() {
            return loadCount.get();
        }
    }

    private static class QueryServiceFixture {
        private final TestShopServiceImpl service;
        private final CacheClient cacheClient;
        private final HashOperations<String, Object, Object> hashOperations;
        private final ValueOperations<String, String> valueOperations;

        private QueryServiceFixture(TestShopServiceImpl service, CacheClient cacheClient,
                                    HashOperations<String, Object, Object> hashOperations,
                                    ValueOperations<String, String> valueOperations) {
            this.service = service;
            this.cacheClient = cacheClient;
            this.hashOperations = hashOperations;
            this.valueOperations = valueOperations;
        }
    }

    private static class Fixture {
        private final TestShopServiceImpl service;
        private final ValueOperations<String, String> valueOperations;
        private final HashOperations<String, Object, Object> hashOperations;

        private Fixture(TestShopServiceImpl service,
                        ValueOperations<String, String> valueOperations,
                        HashOperations<String, Object, Object> hashOperations) {
            this.service = service;
            this.valueOperations = valueOperations;
            this.hashOperations = hashOperations;
        }
    }

    private static class SaveFixture {
        private final TestShopServiceImpl service;
        private final ValueOperations<String, String> valueOperations;

        private SaveFixture(TestShopServiceImpl service, ValueOperations<String, String> valueOperations) {
            this.service = service;
            this.valueOperations = valueOperations;
        }
    }
}
