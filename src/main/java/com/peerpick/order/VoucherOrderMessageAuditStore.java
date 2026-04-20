package com.peerpick.order;

import cn.hutool.json.JSONUtil;
import com.peerpick.utils.RedisConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class VoucherOrderMessageAuditStore {

    private static final Duration AUDIT_TTL = Duration.ofDays(RedisConstants.SECKILL_ORDER_AUDIT_TTL);

    private final StringRedisTemplate stringRedisTemplate;

    public void append(Long orderId, Long userId, Long voucherId, String eventType, String stage, String detail) {
        if (orderId == null || eventType == null) {
            return;
        }
        VoucherOrderMessageAuditEntry entry = new VoucherOrderMessageAuditEntry(
                orderId,
                userId,
                voucherId,
                eventType,
                stage,
                detail,
                currentTimeMillis()
        );
        String key = auditKey(orderId);
        try {
            ListOperations<String, String> listOperations = stringRedisTemplate.opsForList();
            listOperations.rightPush(key, JSONUtil.toJsonStr(entry));
            listOperations.trim(key, -RedisConstants.SECKILL_ORDER_AUDIT_LIMIT, -1);
            stringRedisTemplate.expire(key, AUDIT_TTL);
        } catch (Exception e) {
            log.warn("记录秒杀订单审计轨迹失败，orderId={}, eventType={}", orderId, eventType, e);
        }
    }

    public List<VoucherOrderMessageAuditEntry> query(Long orderId) {
        if (orderId == null) {
            return Collections.emptyList();
        }
        try {
            List<String> auditValues = stringRedisTemplate.opsForList().range(auditKey(orderId), 0, -1);
            if (auditValues == null || auditValues.isEmpty()) {
                return Collections.emptyList();
            }
            List<VoucherOrderMessageAuditEntry> auditEntries = new ArrayList<>(auditValues.size());
            for (String auditValue : auditValues) {
                if (auditValue == null || auditValue.isBlank()) {
                    continue;
                }
                try {
                    auditEntries.add(JSONUtil.toBean(auditValue, VoucherOrderMessageAuditEntry.class));
                } catch (Exception e) {
                    log.warn("解析秒杀订单审计轨迹失败，orderId={}", orderId, e);
                }
            }
            return auditEntries;
        } catch (Exception e) {
            log.warn("查询秒杀订单审计轨迹失败，orderId={}", orderId, e);
            return Collections.emptyList();
        }
    }

    private String auditKey(Long orderId) {
        return RedisConstants.SECKILL_ORDER_AUDIT_KEY + orderId;
    }

    private long currentTimeMillis() {
        return System.currentTimeMillis();
    }
}
