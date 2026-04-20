package com.peerpick.service.impl;

import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
import com.peerpick.entity.VoucherOrder;
import com.peerpick.entity.VoucherOrderStatus;
import com.peerpick.order.VoucherOrderIdGenerator;
import com.peerpick.order.VoucherOrderMessageAuditStore;
import com.peerpick.order.VoucherOrderMessageDedupStore;
import com.peerpick.order.VoucherOrderShardRouter;
import com.peerpick.service.IVoucherOrderService;
import com.peerpick.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoucherOrderServiceImplTest {

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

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
            void handleVoucherOrder(com.peerpick.entity.VoucherOrder voucherOrder) {
                // isolate the stream recovery path from the DB and lock layers
            }

            @Override
            void clearRetryLedgerQuietly(Long orderId) {
                // keep the test focused on stream ack behavior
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

    @Test
    void handlePendingListKeepsRetryableMessagePending() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
        when(stringRedisTemplate.opsForStream()).thenReturn(streamOperations);
        List<String> ledgerEntries = new ArrayList<>();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            void handleVoucherOrder(VoucherOrder voucherOrder) {
                throw new RetryableOrderProcessingException("busy");
            }

            @Override
            void pauseBeforePendingRetry() {
                // avoid sleep in unit tests
            }

            @Override
            void recordRetryLedger(Long orderId, Long userId, Long voucherId, String stage, String reason) {
                ledgerEntries.add(orderId + ":" + userId + ":" + voucherId + ":" + stage + ":" + reason);
            }

            @Override
            void clearRetryLedgerQuietly(Long orderId) {
                // retryable records must stay on the ledger path, not hit Redis cleanup here
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        @SuppressWarnings("unchecked")
        MapRecord<String, Object, Object> record = mock(MapRecord.class);
        when(record.getId()).thenReturn(RecordId.of("2-0"));
        Map<Object, Object> value = new HashMap<>();
        value.put("id", "102");
        value.put("userId", "12");
        value.put("voucherId", "23");
        when(record.getValue()).thenReturn(value);

        when(streamOperations.read(
                any(Consumer.class),
                any(org.springframework.data.redis.connection.stream.StreamReadOptions.class),
                any(StreamOffset.class)
        )).thenReturn(List.of(record));

        service.handlePendingList();

        assertEquals(List.of("102:12:23:stream:busy"), ledgerEntries);
        verify(streamOperations, never()).acknowledge("stream.orders", "g1", RecordId.of("2-0"));
    }

    @Test
    void pollNewOrderRecordsOnceFallsBackToPendingListOnReadFailure() {
        AtomicInteger pendingListCalls = new AtomicInteger();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            List<MapRecord<String, Object, Object>> readNewOrderRecords() {
                throw new IllegalStateException("stream broken");
            }

            @Override
            void handlePendingList() {
                pendingListCalls.incrementAndGet();
            }
        };

        assertDoesNotThrow(service::pollNewOrderRecordsOnce);
        assertEquals(1, pendingListCalls.get());
    }


    @Test
    void handleVoucherOrderThrowsRetryableExceptionWhenUserLockIsBusy() {
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl();
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        IVoucherOrderService proxyService = mock(IVoucherOrderService.class);
        when(redissonClient.getLock("lock:order:11")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(false);
        ReflectionTestUtils.setField(service, "redissonClient", redissonClient);
        ReflectionTestUtils.setField(service, "proxyVoucherOrderService", proxyService);

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setUserId(11L);
        voucherOrder.setVoucherId(22L);

        assertThrows(VoucherOrderServiceImpl.RetryableOrderProcessingException.class,
                () -> service.handleVoucherOrder(voucherOrder));
        verify(proxyService, never()).createVoucherOrder(any(VoucherOrder.class));
    }

    @Test
    void processOrderRecordAcknowledgesAfterCompensation() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
        when(stringRedisTemplate.opsForStream()).thenReturn(streamOperations);
        List<Long> clearedOrderIds = new ArrayList<>();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            void handleVoucherOrder(VoucherOrder voucherOrder) {
                throw new CompensatedOrderProcessingException("compensated", null);
            }

            @Override
            void clearRetryLedgerQuietly(Long orderId) {
                clearedOrderIds.add(orderId);
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        @SuppressWarnings("unchecked")
        MapRecord<String, Object, Object> record = mock(MapRecord.class);
        when(record.getId()).thenReturn(RecordId.of("3-0"));
        Map<Object, Object> value = new HashMap<>();
        value.put("id", "103");
        value.put("userId", "13");
        value.put("voucherId", "24");
        when(record.getValue()).thenReturn(value);

        assertDoesNotThrow(() -> service.processOrderRecord(record));
        assertEquals(List.of(103L), clearedOrderIds);
        verify(streamOperations).acknowledge("stream.orders", "g1", RecordId.of("3-0"));
    }

    @Test
    void processOrderRecordSkipsAlreadyProcessedMessageAndAcknowledgesIt() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
        when(stringRedisTemplate.opsForStream()).thenReturn(streamOperations);
        VoucherOrderMessageDedupStore dedupStore = mock(VoucherOrderMessageDedupStore.class);
        when(dedupStore.isProcessed(201L)).thenReturn(true);
        AtomicInteger handleCalls = new AtomicInteger();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            void handleVoucherOrder(VoucherOrder voucherOrder) {
                handleCalls.incrementAndGet();
            }

            @Override
            void clearRetryLedgerQuietly(Long orderId) {
                // skip Redis cleanup in this focused test
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(service, "voucherOrderMessageDedupStore", dedupStore);

        @SuppressWarnings("unchecked")
        MapRecord<String, Object, Object> record = mock(MapRecord.class);
        when(record.getId()).thenReturn(RecordId.of("4-0"));
        Map<Object, Object> value = new HashMap<>();
        value.put("id", "201");
        value.put("userId", "14");
        value.put("voucherId", "25");
        when(record.getValue()).thenReturn(value);

        assertDoesNotThrow(() -> service.processOrderRecord(record));
        assertEquals(0, handleCalls.get());
        verify(streamOperations).acknowledge("stream.orders", "g1", RecordId.of("4-0"));
        verify(dedupStore).isProcessed(201L);
        verify(dedupStore, never()).markProcessed(any());
    }

    @Test
    void recordRetryLedgerWritesRedisDetailAndIndex() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            long currentTimeMillis() {
                return 123456L;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(1005L);
        voucherOrder.setUserId(15L);
        voucherOrder.setVoucherId(25L);

        service.recordRetryLedger(voucherOrder, "stream", "busy");

        verify(hashOperations).put("seckill:retry:detail:1005", "orderId", "1005");
        verify(hashOperations).put("seckill:retry:detail:1005", "userId", "15");
        verify(hashOperations).put("seckill:retry:detail:1005", "voucherId", "25");
        verify(hashOperations).put("seckill:retry:detail:1005", "stage", "stream");
        verify(hashOperations).put("seckill:retry:detail:1005", "reason", "busy");
        verify(hashOperations).put("seckill:retry:detail:1005", "lastRetryAt", "123456");
        verify(hashOperations).putIfAbsent("seckill:retry:detail:1005", "firstRetryAt", "123456");
        verify(hashOperations).increment("seckill:retry:detail:1005", "attempts", 1L);
        verify(stringRedisTemplate).expire("seckill:retry:detail:1005", java.time.Duration.ofDays(7));
        verify(zSetOperations).add("seckill:retry:ledger", "1005", 123456D);
    }

    @Test
    void queryRetryLedgerReturnsSnapshotWithRecoveryFlags() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1006");
        detail.put("userId", "16");
        detail.put("voucherId", "26");
        detail.put("stage", "stream");
        detail.put("reason", "busy");
        detail.put("firstRetryAt", "123");
        detail.put("lastRetryAt", "456");
        detail.put("attempts", "2");
        when(hashOperations.entries("seckill:retry:detail:1006")).thenReturn(detail);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                return new TrackedReservation(1006L, 16L, 26L);
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return true;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.queryRetryLedger(1006L);

        assertTrue(result.getSuccess());
        VoucherOrderServiceImpl.RetryLedgerEntry entry = (VoucherOrderServiceImpl.RetryLedgerEntry) result.getData();
        assertEquals(1006L, entry.getOrderId());
        assertEquals(16L, entry.getUserId());
        assertEquals(26L, entry.getVoucherId());
        assertEquals("stream", entry.getStage());
        assertEquals("busy", entry.getReason());
        assertEquals(123L, entry.getFirstRetryAt());
        assertEquals(456L, entry.getLastRetryAt());
        assertEquals(2L, entry.getAttempts());
        assertTrue(entry.isTrackedReservationPresent());
        assertTrue(entry.isReservationPresentInRedis());
        assertFalse(entry.isDurableOrderPresent());
        assertTrue(entry.isRecoveryPending());
    }

    @Test
    void queryRetryLedgerSummaryReturnsAggregatedCounts() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);

        Map<Object, Object> pendingDetail = new HashMap<>();
        pendingDetail.put("orderId", "1012");
        pendingDetail.put("userId", "21");
        pendingDetail.put("voucherId", "31");
        pendingDetail.put("stage", "reconcile");
        pendingDetail.put("reason", "秒杀预占对账补偿失败");
        pendingDetail.put("attempts", "3");
        when(hashOperations.entries("seckill:retry:detail:1012")).thenReturn(pendingDetail);

        Map<Object, Object> deadLetterDetail = new HashMap<>();
        deadLetterDetail.put("orderId", "1013");
        deadLetterDetail.put("userId", "22");
        deadLetterDetail.put("voucherId", "32");
        deadLetterDetail.put("stage", "dead-letter");
        deadLetterDetail.put("reason", "人工转入死信:订单正在处理中");
        deadLetterDetail.put("attempts", "1");
        when(hashOperations.entries("seckill:retry:detail:1013")).thenReturn(deadLetterDetail);

        Map<Object, Object> recoveredDetail = new HashMap<>();
        recoveredDetail.put("orderId", "1014");
        recoveredDetail.put("userId", "23");
        recoveredDetail.put("voucherId", "33");
        recoveredDetail.put("stage", "stream");
        recoveredDetail.put("reason", "订单正在处理中");
        recoveredDetail.put("attempts", "2");
        when(hashOperations.entries("seckill:retry:detail:1014")).thenReturn(recoveredDetail);

        when(hashOperations.entries("seckill:retry:detail:1015")).thenReturn(Collections.emptyMap());

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Set<String> listRetryLedgerOrderIds() {
                return Set.of("1012", "1013", "1014", "1015");
            }

            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                if ("1012".equals(orderId)) {
                    return new TrackedReservation(1012L, 21L, 31L);
                }
                return null;
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return Long.valueOf(1014L).equals(orderId);
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return Long.valueOf(31L).equals(voucherId) && Long.valueOf(21L).equals(userId);
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.queryRetryLedgerSummary();

        assertTrue(result.getSuccess());
        VoucherOrderServiceImpl.RetryLedgerSummary summary = (VoucherOrderServiceImpl.RetryLedgerSummary) result.getData();
        assertEquals(4L, summary.getTrackedOrderCount());
        assertEquals(3L, summary.getReadableEntryCount());
        assertEquals(1L, summary.getMissingDetailEntryCount());
        assertEquals(1L, summary.getDeadLetterEntryCount());
        assertEquals(1L, summary.getRecoveryPendingEntryCount());
        assertEquals(1L, summary.getDurableOrderEntryCount());
        assertEquals(2L, summary.getClearableEntryCount());
        assertEquals(1L, summary.getStageCounts().get("reconcile"));
        assertEquals(1L, summary.getStageCounts().get("dead-letter"));
        assertEquals(1L, summary.getStageCounts().get("stream"));
        assertEquals(1L, summary.getRecoveryStateCounts().get("recovery-pending"));
        assertEquals(1L, summary.getRecoveryStateCounts().get("dead-letter"));
        assertEquals(1L, summary.getRecoveryStateCounts().get("durable-order-present"));
        assertEquals(1L, summary.getRecoveryStateCounts().get("missing-detail"));
    }

    @Test
    void clearRetryLedgerEntryRejectsActiveRecoveryState() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1007");
        detail.put("userId", "17");
        detail.put("voucherId", "27");
        when(hashOperations.entries("seckill:retry:detail:1007")).thenReturn(detail);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                return new TrackedReservation(1007L, 17L, 27L);
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return true;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.clearRetryLedgerEntry(1007L);

        assertFalse(result.getSuccess());
        assertEquals("仍存在待恢复预占记录，请先完成补偿或对账", result.getErrorMsg());
        verify(stringRedisTemplate, never()).delete("seckill:retry:detail:1007");
        verify(zSetOperations, never()).remove("seckill:retry:ledger", "1007");
    }

    @Test
    void clearRetryLedgerEntryDeletesResolvedLedger() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1008");
        detail.put("userId", "18");
        detail.put("voucherId", "28");
        detail.put("stage", "reconcile");
        when(hashOperations.entries("seckill:retry:detail:1008")).thenReturn(detail);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return true;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.clearRetryLedgerEntry(1008L);

        assertTrue(result.getSuccess());
        verify(stringRedisTemplate).delete("seckill:retry:detail:1008");
        verify(zSetOperations).remove("seckill:retry:ledger", "1008");
    }

    @Test
    void clearRetryLedgerEntryTreatsAlreadyClearedLedgerAsNoOp() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("seckill:retry:detail:1008")).thenReturn(Collections.emptyMap());
        when(zSetOperations.score("seckill:retry:ledger", "1008")).thenReturn(null);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.clearRetryLedgerEntry(1008L);

        assertTrue(result.getSuccess());
        verify(stringRedisTemplate, never()).delete("seckill:retry:detail:1008");
        verify(zSetOperations, never()).remove("seckill:retry:ledger", "1008");
    }

    @Test
    void replayRetryLedgerEntryReconcilesRecoverableEntry() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1009");
        detail.put("userId", "19");
        detail.put("voucherId", "29");
        detail.put("stage", "reconcile");
        detail.put("reason", "秒杀预占对账补偿失败");
        when(hashOperations.entries("seckill:retry:detail:1009")).thenReturn(detail);
        AtomicInteger replayCalls = new AtomicInteger();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                if (replayCalls.get() > 0) {
                    return null;
                }
                return new TrackedReservation(1009L, 19L, 29L);
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return replayCalls.get() == 0;
            }

            @Override
            void reconcileTrackedReservation(String orderId) {
                replayCalls.incrementAndGet();
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.replayRetryLedgerEntry(1009L);

        assertTrue(result.getSuccess());
        assertEquals(1, replayCalls.get());
    }

    @Test
    void replayRetryLedgerEntryRejectsNonRecoverableEntry() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1010");
        detail.put("userId", "20");
        detail.put("voucherId", "30");
        detail.put("stage", "stream");
        detail.put("reason", "订单正在处理中");
        when(hashOperations.entries("seckill:retry:detail:1010")).thenReturn(detail);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.replayRetryLedgerEntry(1010L);

        assertFalse(result.getSuccess());
        assertEquals("当前台账不存在可重放的恢复状态", result.getErrorMsg());
    }

    @Test
    void replayRetryLedgerEntryTreatsAlreadyClearedLedgerAsNoOp() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("seckill:retry:detail:1010")).thenReturn(Collections.emptyMap());
        when(zSetOperations.score("seckill:retry:ledger", "1010")).thenReturn(null);
        AtomicInteger replayCalls = new AtomicInteger();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            void reconcileTrackedReservation(String orderId) {
                replayCalls.incrementAndGet();
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.replayRetryLedgerEntry(1010L);

        assertTrue(result.getSuccess());
        assertEquals(0, replayCalls.get());
    }

    @Test
    void replayRetryLedgerEntryTreatsDeadLetterEntryAsNoOp() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1011");
        detail.put("userId", "21");
        detail.put("voucherId", "31");
        detail.put("stage", "dead-letter");
        detail.put("reason", "人工转入死信:订单正在处理中");
        when(hashOperations.entries("seckill:retry:detail:1011")).thenReturn(detail);
        AtomicInteger replayCalls = new AtomicInteger();

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }

            @Override
            void reconcileTrackedReservation(String orderId) {
                replayCalls.incrementAndGet();
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.replayRetryLedgerEntry(1011L);

        assertTrue(result.getSuccess());
        assertEquals(0, replayCalls.get());
    }

    @Test
    void markRetryLedgerDeadLetterUpdatesLedgerState() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "1011");
        detail.put("userId", "21");
        detail.put("voucherId", "31");
        detail.put("stage", "stream");
        detail.put("reason", "订单正在处理中");
        when(hashOperations.entries("seckill:retry:detail:1011")).thenReturn(detail);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }

            @Override
            long currentTimeMillis() {
                return 123456L;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.markRetryLedgerDeadLetter(1011L);

        assertTrue(result.getSuccess());
        verify(hashOperations).put("seckill:retry:detail:1011", "stage", "dead-letter");
        verify(hashOperations).put("seckill:retry:detail:1011", "reason", "人工转入死信:订单正在处理中");
        verify(hashOperations).putIfAbsent("seckill:retry:detail:1011", "deadLetterAt", "123456");
        verify(hashOperations).put("seckill:retry:detail:1011", "lastRetryAt", "123456");
        verify(stringRedisTemplate).expire("seckill:retry:detail:1011", java.time.Duration.ofDays(7));
        verify(zSetOperations).add("seckill:retry:ledger", "1011", 123456D);
    }

    @Test
    void markRetryLedgerDeadLetterSkipsRepeatTerminalTransition() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);

        Map<Object, Object> firstDetail = new HashMap<>();
        firstDetail.put("orderId", "1012");
        firstDetail.put("userId", "22");
        firstDetail.put("voucherId", "32");
        firstDetail.put("stage", "stream");
        firstDetail.put("reason", "订单正在处理中");

        Map<Object, Object> deadLetterDetail = new HashMap<>();
        deadLetterDetail.put("orderId", "1012");
        deadLetterDetail.put("userId", "22");
        deadLetterDetail.put("voucherId", "32");
        deadLetterDetail.put("stage", "dead-letter");
        deadLetterDetail.put("reason", "人工转入死信:订单正在处理中");

        when(hashOperations.entries("seckill:retry:detail:1012")).thenReturn(firstDetail, deadLetterDetail);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }

            @Override
            long currentTimeMillis() {
                return 223344L;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result first = service.markRetryLedgerDeadLetter(1012L);
        Result second = service.markRetryLedgerDeadLetter(1012L);

        assertTrue(first.getSuccess());
        assertTrue(second.getSuccess());
        verify(hashOperations, times(1)).put("seckill:retry:detail:1012", "stage", "dead-letter");
        verify(hashOperations, times(1)).put("seckill:retry:detail:1012", "reason", "人工转入死信:订单正在处理中");
        verify(hashOperations, times(1)).putIfAbsent("seckill:retry:detail:1012", "deadLetterAt", "223344");
        verify(hashOperations, times(1)).put("seckill:retry:detail:1012", "lastRetryAt", "223344");
        verify(stringRedisTemplate, times(1)).expire("seckill:retry:detail:1012", java.time.Duration.ofDays(7));
        verify(zSetOperations, times(1)).add("seckill:retry:ledger", "1012", 223344D);
    }

    @Test
    void markRetryLedgerDeadLetterTreatsAlreadyClearedLedgerAsNoOp() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(hashOperations.entries("seckill:retry:detail:1013")).thenReturn(Collections.emptyMap());
        when(zSetOperations.score("seckill:retry:ledger", "1013")).thenReturn(null);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        Result result = service.markRetryLedgerDeadLetter(1013L);

        assertTrue(result.getSuccess());
        verify(hashOperations, never()).put(anyString(), eq("stage"), anyString());
        verify(hashOperations, never()).putIfAbsent(anyString(), eq("deadLetterAt"), anyString());
        verify(zSetOperations, never()).add(anyString(), anyString(), anyDouble());
    }

    @Test
    void replayRetryLedgerEntryRecordsMessageAuditTrail() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);

        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "2001");
        detail.put("userId", "11");
        detail.put("voucherId", "21");
        detail.put("stage", "reconcile");
        detail.put("reason", "人工重放请求");
        when(hashOperations.entries("seckill:retry:detail:2001")).thenReturn(detail);
        VoucherOrderMessageAuditStore auditStore = mock(VoucherOrderMessageAuditStore.class);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return true;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(service, "voucherOrderMessageAuditStore", auditStore);

        Result result = service.replayRetryLedgerEntry(2001L);

        assertTrue(result.getSuccess());
        verify(auditStore).append(2001L, 11L, 21L, "replay", "reconcile", "人工重放请求");
    }

    @Test
    void markRetryLedgerDeadLetterRecordsMessageAuditTrail() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOperations = mock(ZSetOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);

        Map<Object, Object> detail = new HashMap<>();
        detail.put("orderId", "2002");
        detail.put("userId", "12");
        detail.put("voucherId", "22");
        detail.put("stage", "reconcile");
        detail.put("reason", "待转死信");
        when(hashOperations.entries("seckill:retry:detail:2002")).thenReturn(detail);
        VoucherOrderMessageAuditStore auditStore = mock(VoucherOrderMessageAuditStore.class);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return false;
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(service, "voucherOrderMessageAuditStore", auditStore);

        Result result = service.markRetryLedgerDeadLetter(2002L);

        assertTrue(result.getSuccess());
        verify(auditStore, times(2)).append(2002L, 12L, 22L, "dead-letter", "reconcile", anyString());
    }

    @Test
    void reconcileTrackedReservationRecordsMessageAuditTrail() {
        VoucherOrderMessageAuditStore auditStore = mock(VoucherOrderMessageAuditStore.class);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                return new TrackedReservation(2003L, 13L, 23L);
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return true;
            }

            @Override
            Long releaseSeckillReservation(Long voucherId, Long userId) {
                return 1L;
            }

            @Override
            void clearTrackedReservationQuietly(String orderId) {
                // isolate the audit assertion from Redis cleanup details
            }

            @Override
            void clearRetryLedgerQuietly(String orderId) {
                // isolate the audit assertion from Redis cleanup details
            }
        };
        ReflectionTestUtils.setField(service, "voucherOrderMessageAuditStore", auditStore);

        service.reconcileTrackedReservation("2003");

        verify(auditStore).append(2003L, 13L, 23L, "reconcile", "resolved", "对账补偿已完成并清理台账");
    }

    @Test
    void createVoucherOrderCompensatesReservationWhenPersistenceFails() {
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Long countUserVoucherOrders(Long userId, Long voucherId) {
                return 0L;
            }

            @Override
            boolean deductVoucherStock(Long voucherId) {
                return true;
            }

            @Override
            void persistVoucherOrder(VoucherOrder voucherOrder) {
                throw new RuntimeException("db down");
            }

            @Override
            Long releaseSeckillReservation(Long voucherId, Long userId) {
                return 1L;
            }

            @Override
            void clearTrackedReservationQuietly(Long orderId) {
                // isolate compensation assertions from tracking cleanup internals
            }
        };
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock("lock:order:11")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        ReflectionTestUtils.setField(service, "redissonClient", redissonClient);

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(1001L);
        voucherOrder.setUserId(11L);
        voucherOrder.setVoucherId(22L);

        assertThrows(VoucherOrderServiceImpl.CompensatedOrderProcessingException.class,
                () -> service.createVoucherOrder(voucherOrder));
    }

    @Test
    void createVoucherOrderTreatsCompensationFailureAsRetryable() {
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Long countUserVoucherOrders(Long userId, Long voucherId) {
                return 0L;
            }

            @Override
            boolean deductVoucherStock(Long voucherId) {
                return true;
            }

            @Override
            void persistVoucherOrder(VoucherOrder voucherOrder) {
                throw new RuntimeException("db down");
            }

            @Override
            Long releaseSeckillReservation(Long voucherId, Long userId) {
                throw new RuntimeException("redis unavailable");
            }
        };
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock("lock:order:12")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        ReflectionTestUtils.setField(service, "redissonClient", redissonClient);

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(1002L);
        voucherOrder.setUserId(12L);
        voucherOrder.setVoucherId(23L);

        assertThrows(VoucherOrderServiceImpl.RetryableOrderProcessingException.class,
                () -> service.createVoucherOrder(voucherOrder));
    }

    @Test
    void createVoucherOrderUsesUserVoucherGuardBeforePersistence() {
        AtomicInteger persistCalls = new AtomicInteger();
        List<Long> duplicateGuardArgs = new ArrayList<>();
        List<Long> clearedOrderIds = new ArrayList<>();
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Long countUserVoucherOrders(Long userId, Long voucherId) {
                duplicateGuardArgs.add(userId);
                duplicateGuardArgs.add(voucherId);
                return 1L;
            }

            @Override
            boolean deductVoucherStock(Long voucherId) {
                throw new AssertionError("duplicate path should stop before stock deduction");
            }

            @Override
            void persistVoucherOrder(VoucherOrder voucherOrder) {
                persistCalls.incrementAndGet();
            }

            @Override
            void clearTrackedReservationQuietly(Long orderId) {
                clearedOrderIds.add(orderId);
            }
        };
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock("lock:order:15")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        ReflectionTestUtils.setField(service, "redissonClient", redissonClient);

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(1005L);
        voucherOrder.setUserId(15L);
        voucherOrder.setVoucherId(25L);

        assertDoesNotThrow(() -> service.createVoucherOrder(voucherOrder));
        assertEquals(List.of(15L, 25L), duplicateGuardArgs);
        assertEquals(0, persistCalls.get());
        assertEquals(List.of(1005L), clearedOrderIds);
        verify(lock).unlock();
    }

    @Test
    void createVoucherOrderPersistsUnpaidStatus() {
        List<VoucherOrder> persistedOrders = new ArrayList<>();
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Long countUserVoucherOrders(Long userId, Long voucherId) {
                return 0L;
            }

            @Override
            boolean deductVoucherStock(Long voucherId) {
                return true;
            }

            @Override
            void persistVoucherOrder(VoucherOrder voucherOrder) {
                persistedOrders.add(voucherOrder);
            }

            @Override
            void clearTrackedReservationQuietly(Long orderId) {
                // keep the test focused on the initial state transition
            }
        };
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock("lock:order:16")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        ReflectionTestUtils.setField(service, "redissonClient", redissonClient);

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(1006L);
        voucherOrder.setUserId(16L);
        voucherOrder.setVoucherId(26L);

        assertDoesNotThrow(() -> service.createVoucherOrder(voucherOrder));
        assertEquals(1, persistedOrders.size());
        assertEquals(VoucherOrderStatus.UNPAID, persistedOrders.get(0).getOrderStatus());
        assertEquals(Integer.valueOf(VoucherOrderStatus.UNPAID.getCode()), persistedOrders.get(0).getStatus());
        verify(lock).unlock();
    }

    @Test
    void releaseSeckillReservationUsesCompensationScript() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                org.mockito.ArgumentMatchers.<String>anyList(),
                any(),
                any(),
                any(),
                any()
        ))
                .thenReturn(1L);

        service.releaseSeckillReservation(22L, 11L);

        verify(stringRedisTemplate).execute(any(), any(),
                eq("22"), eq("11"), eq("seckill:stock:"), eq("seckill:order:"));
    }

    @Test
    void seckillVoucherReturnsGeneratedOrderIdOnSuccess() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                org.mockito.ArgumentMatchers.<String>anyList(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(0L);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            VoucherOrderIdGenerator.OrderIdAllocation allocateVoucherOrderId(Long userId) {
                return new VoucherOrderIdGenerator.OrderIdAllocation(
                        123456L,
                        userId,
                        new VoucherOrderShardRouter.VoucherOrderShard(2, 1,
                                "tb_voucher_order_01", "tb_voucher_order_reconcile_01")
                );
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        UserDTO user = new UserDTO();
        user.setId(11L);
        UserHolder.saveUser(user);

        Result result = service.seckillVoucher(22L);

        assertTrue(result.getSuccess());
        assertEquals(123456L, result.getData());
    }

    @Test
    void seckillVoucherPassesReservationTrackingArgsToLua() {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                org.mockito.ArgumentMatchers.<String>anyList(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(0L);

        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            VoucherOrderIdGenerator.OrderIdAllocation allocateVoucherOrderId(Long userId) {
                return new VoucherOrderIdGenerator.OrderIdAllocation(
                        99L,
                        userId,
                        new VoucherOrderShardRouter.VoucherOrderShard(2, 1,
                                "tb_voucher_order_01", "tb_voucher_order_reconcile_01")
                );
            }
        };
        ReflectionTestUtils.setField(service, "stringRedisTemplate", stringRedisTemplate);

        UserDTO user = new UserDTO();
        user.setId(11L);
        UserHolder.saveUser(user);

        service.seckillVoucher(22L);

        verify(stringRedisTemplate).execute(any(), any(),
                eq("22"),
                eq("11"),
                eq("99"),
                eq("seckill:reservation:pending"),
                eq("seckill:reservation:detail:"),
                eq("86400000"));
    }

    @Test
    void reconcileStaleReservationsCompensatesTrackedReservationWithoutDurableOrder() {
        List<String> cleared = new ArrayList<>();
        AtomicInteger releaseCalls = new AtomicInteger();
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Set<String> listTrackedReservationOrderIds(long cutoffMillis) {
                return Set.of("1003");
            }

            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                return new TrackedReservation(1003L, 13L, 23L);
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return true;
            }

            @Override
            Long releaseSeckillReservation(Long voucherId, Long userId) {
                releaseCalls.incrementAndGet();
                return 1L;
            }

            @Override
            void clearTrackedReservation(String orderId) {
                cleared.add(orderId);
            }

            @Override
            void clearRetryLedgerQuietly(String orderId) {
                // isolate reconciliation assertions from retry-ledger cleanup internals
            }
        };

        service.reconcileStaleReservations();

        assertEquals(1, releaseCalls.get());
        assertEquals(List.of("1003"), cleared);
    }

    @Test
    void reconcileStaleReservationsKeepsTrackingWhenCompensationFails() {
        List<String> cleared = new ArrayList<>();
        List<String> ledgerEntries = new ArrayList<>();
        VoucherOrderServiceImpl service = new VoucherOrderServiceImpl() {
            @Override
            Set<String> listTrackedReservationOrderIds(long cutoffMillis) {
                return Set.of("1004");
            }

            @Override
            TrackedReservation loadTrackedReservation(String orderId) {
                return new TrackedReservation(1004L, 14L, 24L);
            }

            @Override
            boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
                return false;
            }

            @Override
            boolean hasSeckillReservation(Long voucherId, Long userId) {
                return true;
            }

            @Override
            Long releaseSeckillReservation(Long voucherId, Long userId) {
                throw new RuntimeException("redis down");
            }

            @Override
            void clearTrackedReservation(String orderId) {
                cleared.add(orderId);
            }

            @Override
            void recordRetryLedger(Long orderId, Long userId, Long voucherId, String stage, String reason) {
                ledgerEntries.add(orderId + ":" + userId + ":" + voucherId + ":" + stage + ":" + reason);
            }
        };

        service.reconcileStaleReservations();

        assertEquals(Collections.emptyList(), cleared);
        assertEquals(List.of("1004:14:24:reconcile:秒杀预占对账补偿失败"), ledgerEntries);
    }
}
