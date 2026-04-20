package com.peerpick.order;

import cn.hutool.json.JSONUtil;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoucherOrderMessageAuditStoreTest {

    @Test
    void appendStoresBoundedAuditTrailEntry() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ListOperations<String, String> listOperations = mock(ListOperations.class);
        when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        VoucherOrderMessageAuditStore auditStore = new VoucherOrderMessageAuditStore(stringRedisTemplate);

        auditStore.append(3001L, 4001L, 5001L, "stream-consume", "stream", "消息进入消费链路");

        verify(listOperations).rightPush(eq("seckill:order:audit:3001"), anyString());
        verify(listOperations).trim("seckill:order:audit:3001", -20L, -1L);
        verify(stringRedisTemplate).expire("seckill:order:audit:3001", Duration.ofDays(7));

        String auditJson = verifyPayload(listOperations);
        VoucherOrderMessageAuditEntry entry = JSONUtil.toBean(auditJson, VoucherOrderMessageAuditEntry.class);
        assertEquals(3001L, entry.getOrderId());
        assertEquals(4001L, entry.getUserId());
        assertEquals(5001L, entry.getVoucherId());
        assertEquals("stream-consume", entry.getEventType());
        assertEquals("stream", entry.getStage());
        assertEquals("消息进入消费链路", entry.getDetail());
    }

    private String verifyPayload(ListOperations<String, String> listOperations) {
        return org.mockito.Mockito.mockingDetails(listOperations)
                .getInvocations()
                .stream()
                .filter(invocation -> "rightPush".equals(invocation.getMethod().getName()))
                .findFirst()
                .map(invocation -> (String) invocation.getArguments()[1])
                .orElseThrow();
    }
}
