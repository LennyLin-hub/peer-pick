package com.peerpick.order;

import com.peerpick.utils.RedisConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@RequiredArgsConstructor
public class VoucherOrderMessageDedupStore {

    private static final Duration PROCESSED_TTL = Duration.ofDays(7);
    private static final String PROCESSED_VALUE = "processed";

    private final StringRedisTemplate stringRedisTemplate;

    public boolean isProcessed(Long orderId) {
        if (orderId == null) {
            return false;
        }
        Boolean exists = stringRedisTemplate.hasKey(processedKey(orderId));
        return Boolean.TRUE.equals(exists);
    }

    public void markProcessed(Long orderId) {
        if (orderId == null) {
            return;
        }
        stringRedisTemplate.opsForValue().set(processedKey(orderId), PROCESSED_VALUE, PROCESSED_TTL);
    }

    private String processedKey(Long orderId) {
        return RedisConstants.SECKILL_ORDER_PROCESSED_KEY + orderId;
    }
}
