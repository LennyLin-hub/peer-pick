package com.peerpick.utils;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisIdWorkerTest {

    @Test
    void nextIdUsesOrderPrefixCounterAndPreservesSequenceBits() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(startsWith("icr:order:"))).thenReturn(7L);

        RedisIdWorker redisIdWorker = new RedisIdWorker(stringRedisTemplate);

        long id = redisIdWorker.nextId("order");

        assertTrue(id > 0L);
        assertEquals(7L, id & 0xffffffffL);
        verify(valueOperations).increment(startsWith("icr:order:"));
    }
}
