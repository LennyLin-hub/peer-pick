package com.hmdp.service.impl;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoucherOrderServiceImplTest {

    @Test
    void acknowledgeOrderRecordUsesOrderStreamKey() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
        when(stringRedisTemplate.opsForStream()).thenReturn(streamOperations);
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        service.acknowledgeOrderRecord(RecordId.of("1-0"));

        verify(streamOperations).acknowledge("stream.orders", "g1", RecordId.of("1-0"));
    }

    @Test
    void handlePendingListDrainsPendingMessagesAndAcknowledgesThem() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
        when(stringRedisTemplate.opsForStream()).thenReturn(streamOperations);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            void handleVoucherOrder(com.hmdp.entity.VoucherOrder voucherOrder) {
                // isolate the stream recovery path from the DB and lock layers
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        @SuppressWarnings("unchecked")
        MapRecord<String, Object, Object> record = mock(MapRecord.class);
        when(record.getId()).thenReturn(RecordId.of("1-0"));
        Map<Object, Object> value = new HashMap<>();
        value.put("id", "101");
        value.put("userId", "11");
        value.put("voucherId", "22");
        when(record.getValue()).thenReturn(value);

        when(streamOperations.read(
                any(Consumer.class),
                any(org.springframework.data.redis.connection.stream.StreamReadOptions.class),
                any(StreamOffset.class)
        )).thenReturn(List.of(record), Collections.emptyList());

        service.handlePendingList();

        verify(streamOperations).acknowledge("stream.orders", "g1", RecordId.of("1-0"));
    }
}
