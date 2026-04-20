package com.peerpick.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.peerpick.dto.Result;
import com.peerpick.entity.VoucherOrder;
import com.peerpick.entity.VoucherOrderStatus;
import com.peerpick.mapper.VoucherOrderMapper;
import com.peerpick.order.VoucherOrderIdGenerator;
import com.peerpick.order.VoucherOrderMessageAuditStore;
import com.peerpick.order.VoucherOrderMessageDedupStore;
import com.peerpick.order.VoucherOrderRepository;
import com.peerpick.service.ISeckillVoucherService;
import com.peerpick.service.IVoucherOrderService;
import com.peerpick.utils.UserHolder;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 */
@Slf4j
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {

    private static final String ORDER_STREAM_KEY = "stream.orders";
    private static final String ORDER_STREAM_GROUP = "g1";
    private static final String ORDER_STREAM_CONSUMER = "c1";
    private static final long PENDING_RETRY_BACKOFF_MILLIS = 20L;
    private static final String SECKILL_STOCK_KEY_PREFIX = "seckill:stock:";
    private static final String SECKILL_ORDER_KEY_PREFIX = "seckill:order:";
    private static final String SECKILL_RESERVATION_TRACKING_KEY = "seckill:reservation:pending";
    private static final String SECKILL_RESERVATION_DETAIL_KEY_PREFIX = "seckill:reservation:detail:";
    private static final long SECKILL_RESERVATION_TRACKING_TTL_MILLIS = Duration.ofDays(1).toMillis();
    private static final long SECKILL_RECONCILE_DELAY_MILLIS = Duration.ofMinutes(5).toMillis();
    private static final long SECKILL_RECONCILE_BATCH_SIZE = 20L;
    private static final String SECKILL_RETRY_LEDGER_KEY = "seckill:retry:ledger";
    private static final String SECKILL_RETRY_DETAIL_KEY_PREFIX = "seckill:retry:detail:";
    private static final long SECKILL_RETRY_LEDGER_TTL_MILLIS = Duration.ofDays(7).toMillis();
    private static final String SECKILL_RETRY_STAGE_DEAD_LETTER = "dead-letter";
    private static final String SECKILL_RETRY_DEAD_LETTER_REASON = "人工转入死信";
    private static final String SECKILL_AUDIT_EVENT_STREAM_CONSUME = "stream-consume";
    private static final String SECKILL_AUDIT_EVENT_STREAM_RETRY = "stream-retry";
    private static final String SECKILL_AUDIT_EVENT_STREAM_ACK = "stream-ack";
    private static final String SECKILL_AUDIT_EVENT_STREAM_SKIP = "stream-skip";
    private static final String SECKILL_AUDIT_EVENT_REPLAY = "replay";
    private static final String SECKILL_AUDIT_EVENT_DEAD_LETTER = "dead-letter";
    private static final String SECKILL_AUDIT_EVENT_RECONCILE = "reconcile";

    @Resource
    private ISeckillVoucherService seckillVoucherService;

    @Resource
    private RedissonClient redissonClient;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private VoucherOrderIdGenerator voucherOrderIdGenerator;
    @Resource
    private VoucherOrderMessageDedupStore voucherOrderMessageDedupStore;
    @Resource
    private VoucherOrderMessageAuditStore voucherOrderMessageAuditStore;
    @Resource
    private VoucherOrderRepository voucherOrderRepository;
    @Resource
    @Lazy
    private IVoucherOrderService proxyVoucherOrderService;

    private static final DefaultRedisScript<Long> SECKILL_SCRIPT;
    private static final DefaultRedisScript<Long> SECKILL_COMPENSATE_SCRIPT;

    static {
        SECKILL_SCRIPT = new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
        SECKILL_SCRIPT.setResultType(Long.class);
        SECKILL_COMPENSATE_SCRIPT = new DefaultRedisScript<>();
        SECKILL_COMPENSATE_SCRIPT.setLocation(new ClassPathResource("seckill_compensate.lua"));
        SECKILL_COMPENSATE_SCRIPT.setResultType(Long.class);
    }


    private static final ExecutorService SECKILL_ORDER_EXECUTOR = Executors.newSingleThreadExecutor();

    @PostConstruct
    private void init() {
        SECKILL_ORDER_EXECUTOR.submit(new VoucherOrderHandler());
    }

    private class VoucherOrderHandler implements Runnable {

        @Override
        public void run() {
            handlePendingList();
            while (true) {
                pollNewOrderRecordsOnce();
            }
        }
    }

    void pollNewOrderRecordsOnce() {
        try {
            // 1.获取消息队列中的订单信息 XREADGROUP GROUP g1 c1 COUNT 1 BLOCK 2000 STREAMS stream.orders >
            List<MapRecord<String, Object, Object>> list = readNewOrderRecords();
            // 2.判断订单信息是否为空
            if (list == null || list.isEmpty()) {
                // 如果为null，说明没有消息，继续下一次循环
                return;
            }
            MapRecord<String, Object, Object> record = list.get(0);
            try {
                processOrderRecord(record);
            } catch (RetryableOrderProcessingException e) {
                log.warn("订单处理暂时受阻，等待后续重试，recordId={}, reason={}", record.getId(), e.getMessage());
            }
        } catch (Exception e) {
            log.error("处理订单异常", e);
            handlePendingList();
        }
    }

        @Scheduled(fixedDelay = 30000)
        synchronized void handlePendingList() {
            while (true) {
                try {
                    // 1.获取pending-list中的订单信息 XREADGROUP GROUP g1 c1 COUNT 1 BLOCK 2000 STREAMS s1 0
                    List<MapRecord<String, Object, Object>> list = readPendingOrderRecords();
                    // 2.判断订单信息是否为空
                    if (list == null || list.isEmpty()) {
                        // 如果为null，说明没有异常消息，结束循环
                        break;
                    }
                    MapRecord<String, Object, Object> record = list.get(0);
                    try {
                        processOrderRecord(record);
                    } catch (RetryableOrderProcessingException e) {
                        log.warn("pending-list订单仍在处理中，保留消息等待下次重试，recordId={}, reason={}", record.getId(), e.getMessage());
                        pauseBeforePendingRetry();
                        break;
                    }
                } catch (Exception e) {
                    log.error("处理pending-list订单异常", e);
                    pauseBeforePendingRetry();
                    break;
                }
            }
        }

    List<MapRecord<String, Object, Object>> readNewOrderRecords() {
        return stringRedisTemplate.opsForStream().read(
                Consumer.from(ORDER_STREAM_GROUP, ORDER_STREAM_CONSUMER),
                StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                StreamOffset.create(ORDER_STREAM_KEY, ReadOffset.lastConsumed())
        );
    }

    List<MapRecord<String, Object, Object>> readPendingOrderRecords() {
        return stringRedisTemplate.opsForStream().read(
                Consumer.from(ORDER_STREAM_GROUP, ORDER_STREAM_CONSUMER),
                StreamReadOptions.empty().count(1),
                StreamOffset.create(ORDER_STREAM_KEY, ReadOffset.from("0"))
        );
    }

    void processOrderRecord(MapRecord<String, Object, Object> record) {
        VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(record.getValue(), new VoucherOrder(), true);
        try {
            recordOrderAudit(voucherOrder, SECKILL_AUDIT_EVENT_STREAM_CONSUME, "stream", "接收到Redis Stream订单消息");
            if (isVoucherOrderProcessed(voucherOrder.getId())) {
                clearRetryLedgerQuietly(voucherOrder.getId());
                recordOrderAudit(voucherOrder, SECKILL_AUDIT_EVENT_STREAM_SKIP, "processed", "订单已处理，跳过重复消息");
                acknowledgeOrderRecord(record.getId());
                return;
            }
            handleVoucherOrder(voucherOrder);
            markVoucherOrderProcessed(voucherOrder.getId());
            clearRetryLedgerQuietly(voucherOrder.getId());
        } catch (RetryableOrderProcessingException e) {
            recordRetryLedger(voucherOrder, "stream", e.getMessage());
            recordOrderAudit(voucherOrder, SECKILL_AUDIT_EVENT_STREAM_RETRY, "stream", e.getMessage());
            throw e;
        } catch (CompensatedOrderProcessingException e) {
            markVoucherOrderProcessed(voucherOrder.getId());
            clearRetryLedgerQuietly(voucherOrder.getId());
            recordOrderAudit(voucherOrder, SECKILL_AUDIT_EVENT_RECONCILE, "compensated", e.getMessage());
            log.warn("订单处理失败，已回滚Redis预留，recordId={}, orderId={}, reason={}",
                    record.getId(), voucherOrder.getId(), e.getMessage());
        }
        recordOrderAudit(voucherOrder, SECKILL_AUDIT_EVENT_STREAM_ACK, "stream", "订单消息处理完成并确认");
        acknowledgeOrderRecord(record.getId());
    }

    void pauseBeforePendingRetry() {
        try {
            Thread.sleep(PENDING_RETRY_BACKOFF_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void handleVoucherOrder(VoucherOrder voucherOrder) {
        Long userId = voucherOrder.getUserId();
        RLock lock = redissonClient.getLock("lock:order:" + userId);
        boolean isLocked = lock.tryLock();
        if (!isLocked) {
            throw new RetryableOrderProcessingException("订单正在处理中");
        }
        try {
            // 该方法非主线程调用，代理对象需要在主线程中获取。
            proxyVoucherOrderService.createVoucherOrder(voucherOrder);
        } finally {
            lock.unlock();
        }
    }

    void acknowledgeOrderRecord(RecordId recordId) {
        stringRedisTemplate.opsForStream().acknowledge(ORDER_STREAM_KEY, ORDER_STREAM_GROUP, recordId);
    }

    @Scheduled(fixedDelay = 60000)
    synchronized void reconcileStaleReservations() {
        Set<String> trackedOrderIds = listTrackedReservationOrderIds(currentTimeMillis() - SECKILL_RECONCILE_DELAY_MILLIS);
        if (trackedOrderIds == null || trackedOrderIds.isEmpty()) {
            return;
        }
        for (String orderId : trackedOrderIds) {
            reconcileTrackedReservation(orderId);
        }
    }

    Set<String> listTrackedReservationOrderIds(long cutoffMillis) {
        return stringRedisTemplate.opsForZSet()
                .rangeByScore(SECKILL_RESERVATION_TRACKING_KEY, 0, cutoffMillis, 0, SECKILL_RECONCILE_BATCH_SIZE);
    }

    void reconcileTrackedReservation(String orderId) {
        TrackedReservation trackedReservation = loadTrackedReservation(orderId);
        if (trackedReservation == null) {
            recordOrderAudit(Long.valueOf(orderId), null, null, SECKILL_AUDIT_EVENT_RECONCILE,
                    "tracked-missing", "对账时未找到跟踪记录，清理遗留台账");
            clearTrackedReservationQuietly(orderId);
            clearRetryLedgerQuietly(orderId);
            return;
        }
        if (hasDurableVoucherOrder(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId())) {
            recordOrderAudit(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                    SECKILL_AUDIT_EVENT_RECONCILE, "durable-present", "对账发现订单已落库，清理台账");
            clearTrackedReservationQuietly(orderId);
            clearRetryLedgerQuietly(orderId);
            return;
        }
        if (!hasSeckillReservation(trackedReservation.getVoucherId(), trackedReservation.getUserId())) {
            log.warn("秒杀预占对账发现跟踪记录缺少Redis预留，清理跟踪，orderId={}, userId={}, voucherId={}",
                    trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId());
            recordOrderAudit(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                    SECKILL_AUDIT_EVENT_RECONCILE, "reservation-missing", "对账发现Redis预占已缺失，清理台账");
            clearTrackedReservationQuietly(orderId);
            clearRetryLedgerQuietly(orderId);
            return;
        }
        try {
            Long released = releaseSeckillReservation(trackedReservation.getVoucherId(), trackedReservation.getUserId());
            if (released == null) {
                log.warn("秒杀预占对账补偿返回空结果，保留跟踪等待下次重试，orderId={}", trackedReservation.getOrderId());
                recordOrderAudit(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                        SECKILL_AUDIT_EVENT_RECONCILE, "retry", "对账补偿返回空结果，保留重试状态");
                recordRetryLedger(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                        "reconcile", "秒杀预占对账补偿返回空结果");
                return;
            }
            log.warn("秒杀预占对账已回滚Redis预留，orderId={}, userId={}, voucherId={}, reservationReleased={}",
                    trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(), released);
            recordOrderAudit(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                    SECKILL_AUDIT_EVENT_RECONCILE, "resolved", "对账补偿已完成并清理台账");
            clearTrackedReservationQuietly(orderId);
            clearRetryLedgerQuietly(orderId);
        } catch (Exception e) {
            recordOrderAudit(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                    SECKILL_AUDIT_EVENT_RECONCILE, "failed", e.getMessage());
            recordRetryLedger(trackedReservation.getOrderId(), trackedReservation.getUserId(), trackedReservation.getVoucherId(),
                    "reconcile", "秒杀预占对账补偿失败");
            log.warn("秒杀预占对账补偿失败，保留跟踪等待下次重试，orderId={}", trackedReservation.getOrderId(), e);
        }
    }

    Long releaseSeckillReservation(Long voucherId, Long userId) {
        return stringRedisTemplate.execute(
                SECKILL_COMPENSATE_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                userId.toString(),
                SECKILL_STOCK_KEY_PREFIX,
                SECKILL_ORDER_KEY_PREFIX
        );
    }

    void compensateOrderReservation(VoucherOrder voucherOrder, String reason, Exception cause) {
        Long released;
        try {
            released = releaseSeckillReservation(voucherOrder.getVoucherId(), voucherOrder.getUserId());
        } catch (Exception e) {
            throw new RetryableOrderProcessingException("订单补偿执行失败", e);
        }
        if (released == null) {
            throw new RetryableOrderProcessingException("订单补偿执行失败");
        }
        clearTrackedReservationQuietly(voucherOrder.getId());
        log.warn("订单创建失败，已回滚Redis预留，orderId={}, userId={}, voucherId={}, reason={}, reservationReleased={}",
                voucherOrder.getId(), voucherOrder.getUserId(), voucherOrder.getVoucherId(), reason, released);
        throw new CompensatedOrderProcessingException(reason, cause);
    }

    Long countUserVoucherOrders(Long userId, Long voucherId) {
        return voucherOrderRepository.countByUserIdAndVoucherId(userId, voucherId);
    }

    boolean deductVoucherStock(Long voucherId) {
        return seckillVoucherService.update()
                .setSql("stock = stock - 1")
                .eq("voucher_id", voucherId)
                .gt("stock", 0)
                .update();
    }

    void persistVoucherOrder(VoucherOrder voucherOrder) {
        voucherOrderRepository.save(voucherOrder);
    }

    boolean hasDurableVoucherOrder(Long orderId, Long userId, Long voucherId) {
        return voucherOrderRepository.findById(orderId, userId) != null || countUserVoucherOrders(userId, voucherId) > 0;
    }

    boolean hasSeckillReservation(Long voucherId, Long userId) {
        Boolean member = stringRedisTemplate.opsForSet().isMember(SECKILL_ORDER_KEY_PREFIX + voucherId, userId.toString());
        return Boolean.TRUE.equals(member);
    }

    TrackedReservation loadTrackedReservation(String orderId) {
        Map<Object, Object> trackedValues = stringRedisTemplate.opsForHash().entries(SECKILL_RESERVATION_DETAIL_KEY_PREFIX + orderId);
        if (trackedValues == null || trackedValues.isEmpty()) {
            return null;
        }
        Object voucherId = trackedValues.get("voucherId");
        Object userId = trackedValues.get("userId");
        if (voucherId == null || userId == null) {
            return null;
        }
        try {
            return new TrackedReservation(Long.valueOf(orderId), Long.valueOf(userId.toString()), Long.valueOf(voucherId.toString()));
        } catch (NumberFormatException e) {
            log.warn("秒杀预占跟踪记录格式错误，orderId={}", orderId, e);
            return null;
        }
    }

    void clearTrackedReservation(String orderId) {
        stringRedisTemplate.delete(SECKILL_RESERVATION_DETAIL_KEY_PREFIX + orderId);
        stringRedisTemplate.opsForZSet().remove(SECKILL_RESERVATION_TRACKING_KEY, orderId);
    }

    void clearTrackedReservationQuietly(Long orderId) {
        clearTrackedReservationQuietly(String.valueOf(orderId));
    }

    void clearTrackedReservationQuietly(String orderId) {
        try {
            clearTrackedReservation(orderId);
        } catch (Exception e) {
            log.warn("清理秒杀预占跟踪失败，orderId={}", orderId, e);
        }
    }

    @Override
    public Result queryRetryLedger(Long orderId) {
        if (orderId == null) {
            return Result.fail("订单id不能为空");
        }
        RetryLedgerEntry entry = loadRetryLedgerEntry(String.valueOf(orderId));
        if (entry == null) {
            return Result.fail("重试台账不存在");
        }
        return Result.ok(entry);
    }

    @Override
    public Result queryRetryLedgerSummary() {
        Set<String> orderIds = listRetryLedgerOrderIds();
        if (orderIds == null || orderIds.isEmpty()) {
            return Result.ok(RetryLedgerSummary.empty());
        }
        long trackedOrderCount = orderIds.size();
        long readableEntryCount = 0L;
        long missingDetailEntryCount = 0L;
        long deadLetterEntryCount = 0L;
        long recoveryPendingEntryCount = 0L;
        long durableOrderEntryCount = 0L;
        long clearableEntryCount = 0L;
        Map<String, Long> stageCounts = new LinkedHashMap<>();
        Map<String, Long> recoveryStateCounts = new LinkedHashMap<>();
        for (String orderId : orderIds) {
            RetryLedgerEntry entry = loadRetryLedgerEntry(orderId);
            if (entry == null) {
                missingDetailEntryCount++;
                incrementCount(recoveryStateCounts, "missing-detail");
                continue;
            }
            readableEntryCount++;
            incrementCount(stageCounts, normalizeRetryStage(entry.getStage()));
            incrementCount(recoveryStateCounts, classifyRetryLedgerState(entry));
            if (SECKILL_RETRY_STAGE_DEAD_LETTER.equals(entry.getStage())) {
                deadLetterEntryCount++;
            }
            if (entry.isRecoveryPending()) {
                recoveryPendingEntryCount++;
            }
            if (entry.isDurableOrderPresent()) {
                durableOrderEntryCount++;
            }
            if (!entry.isRecoveryPending()) {
                clearableEntryCount++;
            }
        }
        return Result.ok(new RetryLedgerSummary(
                trackedOrderCount,
                readableEntryCount,
                missingDetailEntryCount,
                deadLetterEntryCount,
                recoveryPendingEntryCount,
                durableOrderEntryCount,
                clearableEntryCount,
                stageCounts,
                recoveryStateCounts
        ));
    }

    @Override
    public Result queryVoucherOrderMessageAuditTrail(Long orderId) {
        if (orderId == null) {
            return Result.fail("订单id不能为空");
        }
        return Result.ok(voucherOrderMessageAuditStore.query(orderId));
    }

    Set<String> listRetryLedgerOrderIds() {
        return stringRedisTemplate.opsForZSet().range(SECKILL_RETRY_LEDGER_KEY, 0, -1);
    }

    void recordRetryLedger(VoucherOrder voucherOrder, String stage, String reason) {
        if (voucherOrder == null) {
            return;
        }
        recordRetryLedger(voucherOrder.getId(), voucherOrder.getUserId(), voucherOrder.getVoucherId(), stage, reason);
    }

    void recordRetryLedger(Long orderId, Long userId, Long voucherId, String stage, String reason) {
        if (orderId == null || userId == null || voucherId == null) {
            return;
        }
        String detailKey = SECKILL_RETRY_DETAIL_KEY_PREFIX + orderId;
        String now = String.valueOf(currentTimeMillis());
        try {
            stringRedisTemplate.opsForHash().put(detailKey, "orderId", orderId.toString());
            stringRedisTemplate.opsForHash().put(detailKey, "userId", userId.toString());
            stringRedisTemplate.opsForHash().put(detailKey, "voucherId", voucherId.toString());
            stringRedisTemplate.opsForHash().put(detailKey, "stage", stage);
            stringRedisTemplate.opsForHash().put(detailKey, "reason", reason);
            stringRedisTemplate.opsForHash().put(detailKey, "lastRetryAt", now);
            stringRedisTemplate.opsForHash().putIfAbsent(detailKey, "firstRetryAt", now);
            stringRedisTemplate.opsForHash().increment(detailKey, "attempts", 1L);
            stringRedisTemplate.expire(detailKey, Duration.ofMillis(SECKILL_RETRY_LEDGER_TTL_MILLIS));
            stringRedisTemplate.opsForZSet().add(SECKILL_RETRY_LEDGER_KEY, orderId.toString(), currentTimeMillis());
        } catch (Exception e) {
            log.warn("记录秒杀重试台账失败，orderId={}, stage={}", orderId, stage, e);
        }
    }

    void clearRetryLedger(String orderId) {
        stringRedisTemplate.delete(SECKILL_RETRY_DETAIL_KEY_PREFIX + orderId);
        stringRedisTemplate.opsForZSet().remove(SECKILL_RETRY_LEDGER_KEY, orderId);
    }

    @Override
    public Result clearRetryLedgerEntry(Long orderId) {
        if (orderId == null) {
            return Result.fail("订单id不能为空");
        }
        String orderIdText = String.valueOf(orderId);
        RetryLedgerEntry entry = loadRetryLedgerEntry(orderIdText);
        if (entry == null) {
            return clearMissingRetryLedgerEntry(orderIdText);
        }
        if (entry.isRecoveryPending()) {
            return Result.fail("仍存在待恢复预占记录，请先完成补偿或对账");
        }
        try {
            clearRetryLedger(orderIdText);
        } catch (Exception e) {
            log.warn("人工清理秒杀重试台账失败，orderId={}", orderIdText, e);
            return Result.fail("清理秒杀重试台账失败");
        }
        return Result.ok();
    }

    @Override
    public Result replayRetryLedgerEntry(Long orderId) {
        if (orderId == null) {
            return Result.fail("订单id不能为空");
        }
        String orderIdText = String.valueOf(orderId);
        RetryLedgerEntry entry = loadRetryLedgerEntry(orderIdText);
        Long auditOrderId = entry == null ? orderId : entry.getOrderId();
        Long auditUserId = entry == null ? null : entry.getUserId();
        Long auditVoucherId = entry == null ? null : entry.getVoucherId();
        String auditStage = entry == null ? null : entry.getStage();
        recordOrderAudit(auditOrderId, auditUserId, auditVoucherId, SECKILL_AUDIT_EVENT_REPLAY, auditStage, "人工重放请求");
        if (entry == null) {
            return isRetryLedgerTracked(orderIdText) ? Result.fail("重试台账详情缺失，无法重放") : Result.ok();
        }
        if (entry.isDurableOrderPresent()) {
            try {
                clearRetryLedger(orderIdText);
            } catch (Exception e) {
                log.warn("重放秒杀重试台账时清理已恢复订单失败，orderId={}", orderIdText, e);
                return Result.fail("订单已恢复，但清理重试台账失败");
            }
            return Result.ok();
        }
        if (isDeadLetterEntry(entry)) {
            return Result.ok();
        }
        if (!entry.isRecoveryPending()) {
            return Result.fail("当前台账不存在可重放的恢复状态");
        }
        try {
            reconcileTrackedReservation(orderIdText);
        } catch (Exception e) {
            log.warn("人工重放秒杀重试台账失败，orderId={}", orderIdText, e);
            return Result.fail("重放秒杀重试台账失败");
        }
        RetryLedgerEntry replayedEntry = loadRetryLedgerEntry(orderIdText);
        if (replayedEntry == null) {
            return isRetryLedgerTracked(orderIdText) ? Result.fail("重放后台账详情缺失") : Result.ok();
        }
        if (replayedEntry.isRecoveryPending()) {
            return Result.fail("重放后仍存在待恢复预占记录");
        }
        return Result.ok();
    }

    @Override
    public Result markRetryLedgerDeadLetter(Long orderId) {
        if (orderId == null) {
            return Result.fail("订单id不能为空");
        }
        String orderIdText = String.valueOf(orderId);
        RetryLedgerEntry entry = loadRetryLedgerEntry(orderIdText);
        Long auditOrderId = entry == null ? orderId : entry.getOrderId();
        Long auditUserId = entry == null ? null : entry.getUserId();
        Long auditVoucherId = entry == null ? null : entry.getVoucherId();
        String auditStage = entry == null ? null : entry.getStage();
        recordOrderAudit(auditOrderId, auditUserId, auditVoucherId, SECKILL_AUDIT_EVENT_DEAD_LETTER, auditStage, "人工转入死信请求");
        if (entry == null) {
            return isRetryLedgerTracked(orderIdText) ? Result.fail("重试台账详情缺失，无法转入死信") : Result.ok();
        }
        if (entry.isRecoveryPending()) {
            return Result.fail("仍存在待恢复预占记录，请先重放或完成补偿");
        }
        if (isDeadLetterEntry(entry)) {
            return Result.ok();
        }
        if (entry.isDurableOrderPresent()) {
            return Result.fail("订单已恢复完成，请直接清理台账");
        }
        try {
            recordRetryDeadLetter(orderIdText, entry.getReason());
        } catch (Exception e) {
            log.warn("人工标记秒杀死信失败，orderId={}", orderIdText, e);
            return Result.fail("标记秒杀死信失败");
        }
        recordOrderAudit(entry.getOrderId(), entry.getUserId(), entry.getVoucherId(),
                SECKILL_AUDIT_EVENT_DEAD_LETTER, entry.getStage(), "人工转入死信完成");
        return Result.ok();
    }

    void clearRetryLedgerQuietly(Long orderId) {
        if (orderId == null) {
            return;
        }
        clearRetryLedgerQuietly(String.valueOf(orderId));
    }

    void clearRetryLedgerQuietly(String orderId) {
        try {
            clearRetryLedger(orderId);
        } catch (Exception e) {
            log.warn("清理秒杀重试台账失败，orderId={}", orderId, e);
        }
    }

    void recordOrderAudit(VoucherOrder voucherOrder, String eventType, String stage, String detail) {
        if (voucherOrder == null) {
            return;
        }
        recordOrderAudit(voucherOrder.getId(), voucherOrder.getUserId(), voucherOrder.getVoucherId(), eventType, stage, detail);
    }

    void recordOrderAudit(Long orderId, Long userId, Long voucherId, String eventType, String stage, String detail) {
        if (orderId == null || eventType == null) {
            return;
        }
        try {
            voucherOrderMessageAuditStore.append(orderId, userId, voucherId, eventType, stage, detail);
        } catch (Exception e) {
            log.warn("记录秒杀订单审计轨迹失败，orderId={}, eventType={}", orderId, eventType, e);
        }
    }

    void recordRetryDeadLetter(String orderId, String reason) {
        String detailKey = SECKILL_RETRY_DETAIL_KEY_PREFIX + orderId;
        String now = String.valueOf(currentTimeMillis());
        String deadLetterReason = buildDeadLetterReason(reason);
        stringRedisTemplate.opsForHash().put(detailKey, "stage", SECKILL_RETRY_STAGE_DEAD_LETTER);
        stringRedisTemplate.opsForHash().put(detailKey, "reason", deadLetterReason);
        stringRedisTemplate.opsForHash().putIfAbsent(detailKey, "deadLetterAt", now);
        stringRedisTemplate.opsForHash().put(detailKey, "lastRetryAt", now);
        stringRedisTemplate.expire(detailKey, Duration.ofMillis(SECKILL_RETRY_LEDGER_TTL_MILLIS));
        stringRedisTemplate.opsForZSet().add(SECKILL_RETRY_LEDGER_KEY, orderId, currentTimeMillis());
    }

    void incrementCount(Map<String, Long> counts, String key) {
        counts.merge(key, 1L, Long::sum);
    }

    String normalizeRetryStage(String stage) {
        return stage == null || stage.isBlank() ? "unknown" : stage;
    }

    String classifyRetryLedgerState(RetryLedgerEntry entry) {
        if (entry.isRecoveryPending()) {
            return "recovery-pending";
        }
        if (isDeadLetterEntry(entry)) {
            return "dead-letter";
        }
        if (entry.isDurableOrderPresent()) {
            return "durable-order-present";
        }
        return "clearable";
    }

    Result clearMissingRetryLedgerEntry(String orderId) {
        if (!isRetryLedgerTracked(orderId)) {
            return Result.ok();
        }
        try {
            clearRetryLedger(orderId);
        } catch (Exception e) {
            log.warn("清理缺失详情的秒杀重试台账失败，orderId={}", orderId, e);
            return Result.fail("清理秒杀重试台账失败");
        }
        return Result.ok();
    }

    boolean isRetryLedgerTracked(String orderId) {
        return stringRedisTemplate.opsForZSet().score(SECKILL_RETRY_LEDGER_KEY, orderId) != null;
    }

    boolean isDeadLetterEntry(RetryLedgerEntry entry) {
        return entry != null && SECKILL_RETRY_STAGE_DEAD_LETTER.equals(entry.getStage());
    }

    String buildDeadLetterReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return SECKILL_RETRY_DEAD_LETTER_REASON;
        }
        if (reason.startsWith(SECKILL_RETRY_DEAD_LETTER_REASON)) {
            return reason;
        }
        return SECKILL_RETRY_DEAD_LETTER_REASON + ":" + reason;
    }

    RetryLedgerEntry loadRetryLedgerEntry(String orderId) {
        Map<Object, Object> retryValues = stringRedisTemplate.opsForHash().entries(SECKILL_RETRY_DETAIL_KEY_PREFIX + orderId);
        if (retryValues == null || retryValues.isEmpty()) {
            return null;
        }
        Long retryOrderId = parseRetryLedgerLong(retryValues.get("orderId"), "orderId", orderId);
        Long userId = parseRetryLedgerLong(retryValues.get("userId"), "userId", orderId);
        Long voucherId = parseRetryLedgerLong(retryValues.get("voucherId"), "voucherId", orderId);
        Long firstRetryAt = parseRetryLedgerLong(retryValues.get("firstRetryAt"), "firstRetryAt", orderId);
        Long lastRetryAt = parseRetryLedgerLong(retryValues.get("lastRetryAt"), "lastRetryAt", orderId);
        Long attempts = parseRetryLedgerLong(retryValues.get("attempts"), "attempts", orderId);
        TrackedReservation trackedReservation = loadTrackedReservation(orderId);
        Long effectiveOrderId = retryOrderId != null ? retryOrderId : parseRetryLedgerLong(orderId, "orderId", orderId);
        Long effectiveUserId = trackedReservation != null ? trackedReservation.getUserId() : userId;
        Long effectiveVoucherId = trackedReservation != null ? trackedReservation.getVoucherId() : voucherId;
        boolean durableOrderPresent = effectiveOrderId != null
                && effectiveUserId != null
                && effectiveVoucherId != null
                && hasDurableVoucherOrder(effectiveOrderId, effectiveUserId, effectiveVoucherId);
        boolean reservationPresentInRedis = effectiveUserId != null
                && effectiveVoucherId != null
                && hasSeckillReservation(effectiveVoucherId, effectiveUserId);
        return new RetryLedgerEntry(
                effectiveOrderId,
                effectiveUserId,
                effectiveVoucherId,
                retryValues.get("stage") == null ? null : retryValues.get("stage").toString(),
                retryValues.get("reason") == null ? null : retryValues.get("reason").toString(),
                firstRetryAt,
                lastRetryAt,
                attempts,
                trackedReservation != null,
                durableOrderPresent,
                reservationPresentInRedis
        );
    }

    Long parseRetryLedgerLong(Object rawValue, String fieldName, String orderId) {
        if (rawValue == null) {
            return null;
        }
        try {
            return Long.valueOf(rawValue.toString());
        } catch (NumberFormatException e) {
            log.warn("秒杀重试台账字段格式错误，orderId={}, field={}", orderId, fieldName, e);
            return null;
        }
    }

    long currentTimeMillis() {
        return System.currentTimeMillis();
    }



    /*private BlockingQueue<VoucherOrder> orderTasks = new ArrayBlockingQueue<>(1024 * 1024);
    private class VoucherOrderHandler implements Runnable{

        @Override
        public void run() {
            while (true){
                try {
                    // 1.获取队列中的订单信息
                    VoucherOrder voucherOrder = orderTasks.take();
                    // 2.创建订单
                    createVoucherOrder(voucherOrder);
                } catch (Exception e) {
                    log.error("处理订单异常", e);
                }
            }
        }
    }*/

    @Transactional
    @Override
    public void createVoucherOrder(VoucherOrder voucherOrder) {
        Long userId = voucherOrder.getUserId();
        Long voucherId = voucherOrder.getVoucherId();
        // 创建锁对象
        RLock redisLock = redissonClient.getLock("lock:order:" + userId);
        // 尝试获取锁
        boolean isLock = redisLock.tryLock();
        // 判断
        if (!isLock) {
            throw new RetryableOrderProcessingException("订单创建锁竞争");
        }

        try {
            // 5.1.查询订单
            Long count = countUserVoucherOrders(userId, voucherId);
            // 5.2.判断是否存在
            if (count > 0) {
                // 用户已经购买过了
                log.error("不允许重复下单！");
                clearTrackedReservationQuietly(voucherOrder.getId());
                return;
            }

            // 6.扣减库存
            boolean success = deductVoucherStock(voucherId);
            if (!success) {
                compensateOrderReservation(voucherOrder, "数据库库存扣减失败", null);
            }

            // 7.创建订单
            voucherOrder.setStatus(VoucherOrderStatus.UNPAID);
            try {
                persistVoucherOrder(voucherOrder);
            } catch (DuplicateKeyException e) {
                log.warn("订单已存在，忽略重复下单请求，userId={}, voucherId={}, orderId={}", userId, voucherId, voucherOrder.getId());
            } catch (RuntimeException e) {
                compensateOrderReservation(voucherOrder, "订单落库失败", e);
            }
            clearTrackedReservationQuietly(voucherOrder.getId());
        } finally {
            // 释放锁
            redisLock.unlock();
        }
    }

    @Override
    public Result seckillVoucher(Long voucherId) {
        Long userId = UserHolder.getUser().getId();
        VoucherOrderIdGenerator.OrderIdAllocation orderIdAllocation = allocateVoucherOrderId(userId);
        long orderId = orderIdAllocation.getOrderId();
        // 1.执行lua脚本
        Long result = stringRedisTemplate.execute(
                SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                userId.toString(),
                String.valueOf(orderId),
                SECKILL_RESERVATION_TRACKING_KEY,
                SECKILL_RESERVATION_DETAIL_KEY_PREFIX,
                String.valueOf(SECKILL_RESERVATION_TRACKING_TTL_MILLIS)
        );
        int r = result.intValue();
        // 2.判断结果是否为0
        if (r != 0) {
            // 2.1.不为0 ，代表没有购买资格
            return Result.fail(r == 1 ? "库存不足" : "不能重复下单");
        }
        // 3. 订单消息已经写入 Stream，直接返回订单号
        return Result.ok(orderId);
    }

    VoucherOrderIdGenerator.OrderIdAllocation allocateVoucherOrderId(Long userId) {
        return voucherOrderIdGenerator.nextId(userId);
    }

    boolean isVoucherOrderProcessed(Long orderId) {
        return voucherOrderMessageDedupStore != null && voucherOrderMessageDedupStore.isProcessed(orderId);
    }

    void markVoucherOrderProcessed(Long orderId) {
        if (voucherOrderMessageDedupStore != null) {
            voucherOrderMessageDedupStore.markProcessed(orderId);
        }
    }

    static class RetryableOrderProcessingException extends RuntimeException {
        RetryableOrderProcessingException(String message) {
            super(message);
        }

        RetryableOrderProcessingException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static class CompensatedOrderProcessingException extends RuntimeException {
        CompensatedOrderProcessingException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static class TrackedReservation {
        private final Long orderId;
        private final Long userId;
        private final Long voucherId;

        TrackedReservation(Long orderId, Long userId, Long voucherId) {
            this.orderId = orderId;
            this.userId = userId;
            this.voucherId = voucherId;
        }

        Long getOrderId() {
            return orderId;
        }

        Long getUserId() {
            return userId;
        }

        Long getVoucherId() {
            return voucherId;
        }
    }

    @Getter
    static class RetryLedgerEntry {
        private final Long orderId;
        private final Long userId;
        private final Long voucherId;
        private final String stage;
        private final String reason;
        private final Long firstRetryAt;
        private final Long lastRetryAt;
        private final Long attempts;
        private final boolean trackedReservationPresent;
        private final boolean durableOrderPresent;
        private final boolean reservationPresentInRedis;

        RetryLedgerEntry(Long orderId, Long userId, Long voucherId, String stage, String reason,
                         Long firstRetryAt, Long lastRetryAt, Long attempts,
                         boolean trackedReservationPresent, boolean durableOrderPresent,
                         boolean reservationPresentInRedis) {
            this.orderId = orderId;
            this.userId = userId;
            this.voucherId = voucherId;
            this.stage = stage;
            this.reason = reason;
            this.firstRetryAt = firstRetryAt;
            this.lastRetryAt = lastRetryAt;
            this.attempts = attempts;
            this.trackedReservationPresent = trackedReservationPresent;
            this.durableOrderPresent = durableOrderPresent;
            this.reservationPresentInRedis = reservationPresentInRedis;
        }

        boolean isRecoveryPending() {
            return trackedReservationPresent && reservationPresentInRedis && !durableOrderPresent;
        }
    }

    @Getter
    static class RetryLedgerSummary {
        private final Long trackedOrderCount;
        private final Long readableEntryCount;
        private final Long missingDetailEntryCount;
        private final Long deadLetterEntryCount;
        private final Long recoveryPendingEntryCount;
        private final Long durableOrderEntryCount;
        private final Long clearableEntryCount;
        private final Map<String, Long> stageCounts;
        private final Map<String, Long> recoveryStateCounts;

        RetryLedgerSummary(Long trackedOrderCount, Long readableEntryCount, Long missingDetailEntryCount,
                           Long deadLetterEntryCount, Long recoveryPendingEntryCount, Long durableOrderEntryCount,
                           Long clearableEntryCount, Map<String, Long> stageCounts, Map<String, Long> recoveryStateCounts) {
            this.trackedOrderCount = trackedOrderCount;
            this.readableEntryCount = readableEntryCount;
            this.missingDetailEntryCount = missingDetailEntryCount;
            this.deadLetterEntryCount = deadLetterEntryCount;
            this.recoveryPendingEntryCount = recoveryPendingEntryCount;
            this.durableOrderEntryCount = durableOrderEntryCount;
            this.clearableEntryCount = clearableEntryCount;
            this.stageCounts = stageCounts;
            this.recoveryStateCounts = recoveryStateCounts;
        }

        static RetryLedgerSummary empty() {
            return new RetryLedgerSummary(
                    0L,
                    0L,
                    0L,
                    0L,
                    0L,
                    0L,
                    0L,
                    Collections.emptyMap(),
                    Collections.emptyMap()
            );
        }
    }


    /*@Override
    public Result seckillVoucher(Long voucherId) {
        Long userId = UserHolder.getUser().getId();
        // 1.执行lua脚本
        Long result = stringRedisTemplate.execute(
                SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(), userId.toString()
        );
        int r = result.intValue();
        // 2.判断结果是否为0
        if (r != 0) {
            // 2.1.不为0 ，代表没有购买资格
            return Result.fail(r == 1 ? "库存不足" : "不能重复下单");
        }
        // 2.2.为0 ，有购买资格，把下单信息保存到阻塞队列
        VoucherOrder voucherOrder = new VoucherOrder();
        // 2.3.订单id
        long orderId = redisIdWorker.nextId("order");
        voucherOrder.setId(orderId);
        // 2.4.用户id
        voucherOrder.setUserId(userId);
        // 2.5.代金券id
        voucherOrder.setVoucherId(voucherId);
        // 2.6.放入阻塞队列
        orderTasks.add(voucherOrder);

        // 3.返回订单id
        return Result.ok(orderId);
    }*/
    /*@Override
    public Result seckillVoucher(Long voucherId) {
        // 1.查询优惠券
        SeckillVoucher voucher = seckillVoucherService.getById(voucherId);
        // 2.判断秒杀是否开始
        if (voucher.getBeginTime().isAfter(LocalDateTime.now())) {
            // 尚未开始
            return Result.fail("秒杀尚未开始！");
        }
        // 3.判断秒杀是否已经结束
        if (voucher.getEndTime().isBefore(LocalDateTime.now())) {
            // 尚未开始
            return Result.fail("秒杀已经结束！");
        }
        // 4.判断库存是否充足
        if (voucher.getStock() < 1) {
            // 库存不足
            return Result.fail("库存不足！");
        }

        return createVoucherOrder(voucherId);
    }



    @Transactional
    public Result createVoucherOrder(Long voucherId) {
        // 5.一人一单
        Long userId = UserHolder.getUser().getId();

        // 创建锁对象
        RLock redisLock = redissonClient.getLock("lock:order:" + userId);
        // 尝试获取锁
        boolean isLock = redisLock.tryLock();
        // 判断
        if(!isLock){
            // 获取锁失败，直接返回失败或者重试
            return Result.fail("不允许重复下单！");
        }

        try {
            // 5.1.查询订单
            int count = query().eq("user_id", userId).eq("voucher_id", voucherId).count();
            // 5.2.判断是否存在
            if (count > 0) {
                // 用户已经购买过了
                return Result.fail("用户已经购买过一次！");
            }

            // 6.扣减库存
            boolean success = seckillVoucherService.update()
                    .setSql("stock = stock - 1") // set stock = stock - 1
                    .eq("voucher_id", voucherId).gt("stock", 0) // where id = ? and stock > 0
                    .update();
            if (!success) {
                // 扣减失败
                return Result.fail("库存不足！");
            }

            // 7.创建订单
            VoucherOrder voucherOrder = new VoucherOrder();
            // 7.1.订单id
            long orderId = redisIdWorker.nextId("order");
            voucherOrder.setId(orderId);
            // 7.2.用户id
            voucherOrder.setUserId(userId);
            // 7.3.代金券id
            voucherOrder.setVoucherId(voucherId);
            save(voucherOrder);

            // 7.返回订单id
            return Result.ok(orderId);
        } finally {
            // 释放锁
            redisLock.unlock();
        }

    }*/
    /*@Transactional
    public Result createVoucherOrder(Long voucherId) {
        // 5.一人一单
        Long userId = UserHolder.getUser().getId();

        // 创建锁对象
        SimpleRedisLock redisLock = new SimpleRedisLock("order:" + userId, stringRedisTemplate);
        // 尝试获取锁
        boolean isLock = redisLock.tryLock(1200);
        // 判断
        if(!isLock){
            // 获取锁失败，直接返回失败或者重试
            return Result.fail("不允许重复下单！");
        }

        try {
            // 5.1.查询订单
            int count = query().eq("user_id", userId).eq("voucher_id", voucherId).count();
            // 5.2.判断是否存在
            if (count > 0) {
                // 用户已经购买过了
                return Result.fail("用户已经购买过一次！");
            }

            // 6.扣减库存
            boolean success = seckillVoucherService.update()
                    .setSql("stock = stock - 1") // set stock = stock - 1
                    .eq("voucher_id", voucherId).gt("stock", 0) // where id = ? and stock > 0
                    .update();
            if (!success) {
                // 扣减失败
                return Result.fail("库存不足！");
            }

            // 7.创建订单
            VoucherOrder voucherOrder = new VoucherOrder();
            // 7.1.订单id
            long orderId = redisIdWorker.nextId("order");
            voucherOrder.setId(orderId);
            // 7.2.用户id
            voucherOrder.setUserId(userId);
            // 7.3.代金券id
            voucherOrder.setVoucherId(voucherId);
            save(voucherOrder);

            // 7.返回订单id
            return Result.ok(orderId);
        } finally {
            // 释放锁
            redisLock.unlock();
        }

    }*/

    /*@Transactional
    public Result createVoucherOrder(Long voucherId) {
        // 5.一人一单
        Long userId = UserHolder.getUser().getId();

        synchronized (userId.toString().intern()) {
            // 5.1.查询订单
            int count = query().eq("user_id", userId).eq("voucher_id", voucherId).count();
            // 5.2.判断是否存在
            if (count > 0) {
                // 用户已经购买过了
                return Result.fail("用户已经购买过一次！");
            }

            // 6.扣减库存
            boolean success = seckillVoucherService.update()
                    .setSql("stock = stock - 1") // set stock = stock - 1
                    .eq("voucher_id", voucherId).gt("stock", 0) // where id = ? and stock > 0
                    .update();
            if (!success) {
                // 扣减失败
                return Result.fail("库存不足！");
            }

            // 7.创建订单
            VoucherOrder voucherOrder = new VoucherOrder();
            // 7.1.订单id
            long orderId = redisIdWorker.nextId("order");
            voucherOrder.setId(orderId);
            // 7.2.用户id
            voucherOrder.setUserId(userId);
            // 7.3.代金券id
            voucherOrder.setVoucherId(voucherId);
            save(voucherOrder);

            // 7.返回订单id
            return Result.ok(orderId);
        }
    }*/
}
