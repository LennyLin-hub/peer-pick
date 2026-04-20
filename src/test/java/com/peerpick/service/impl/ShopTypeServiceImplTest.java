package com.peerpick.service.impl;

import com.peerpick.dto.Result;
import com.peerpick.entity.ShopType;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.peerpick.utils.RedisConstants.CACHE_SHOPTYPE_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopTypeServiceImplTest {

    @Test
    void queryShopTypeListLoadsFromDbWhenRedisListIsNull() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ListOperations<String, String> listOperations = mock(ListOperations.class);
        when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.range(CACHE_SHOPTYPE_KEY, 0, -1)).thenReturn(null);
        TestShopTypeServiceImpl service = new TestShopTypeServiceImpl(Arrays.asList(
                new ShopType().setId(1L).setName("food"),
                new ShopType().setId(2L).setName("hotel")
        ));
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.queryshopTypeList();

        assertTrue(result.getSuccess());
        assertEquals(2, ((List<?>) result.getData()).size());
        verify(listOperations).rightPushAll(eq(CACHE_SHOPTYPE_KEY), anyList());
    }

    @Test
    void queryShopTypeListReturnsCachedDataWhenPresent() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ListOperations<String, String> listOperations = mock(ListOperations.class);
        when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.range(CACHE_SHOPTYPE_KEY, 0, -1)).thenReturn(Arrays.asList(
                "{\"id\":1,\"name\":\"food\",\"sort\":1}",
                "{\"id\":2,\"name\":\"hotel\",\"sort\":2}"
        ));
        TestShopTypeServiceImpl service = new TestShopTypeServiceImpl(Collections.singletonList(
                new ShopType().setId(3L).setName("unused")
        ));
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.queryshopTypeList();

        assertTrue(result.getSuccess());
        List<?> data = (List<?>) result.getData();
        assertEquals(2, data.size());
        verify(listOperations, never()).rightPushAll(eq(CACHE_SHOPTYPE_KEY), anyList());
    }

    @Test
    void queryShopTypeListFailsWhenDbReturnsNoData() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ListOperations<String, String> listOperations = mock(ListOperations.class);
        when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        when(listOperations.range(CACHE_SHOPTYPE_KEY, 0, -1)).thenReturn(Collections.emptyList());
        TestShopTypeServiceImpl service = new TestShopTypeServiceImpl(null);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.queryshopTypeList();

        assertFalse(result.getSuccess());
        assertEquals("不存在分类", result.getErrorMsg());
    }

    private static class TestShopTypeServiceImpl extends ShopTypeServiceImpl {
        private final List<ShopType> shopTypes;

        private TestShopTypeServiceImpl(List<ShopType> shopTypes) {
            this.shopTypes = shopTypes;
        }

        @Override
        protected List<ShopType> loadShopTypeList() {
            return shopTypes;
        }
    }
}
