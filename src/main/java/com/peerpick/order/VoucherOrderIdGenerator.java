package com.peerpick.order;

import com.peerpick.utils.RedisIdWorker;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VoucherOrderIdGenerator {

    private static final String ORDER_ID_KEY_PREFIX = "order";

    private final RedisIdWorker redisIdWorker;
    private final VoucherOrderShardRouter voucherOrderShardRouter;

    public OrderIdAllocation nextId(Long userId) {
        VoucherOrderShardRouter.VoucherOrderShard shard = voucherOrderShardRouter.routeByUserId(userId);
        long orderId = redisIdWorker.nextId(ORDER_ID_KEY_PREFIX);
        return new OrderIdAllocation(orderId, userId, shard);
    }

    @Getter
    public static final class OrderIdAllocation {
        private final long orderId;
        private final Long userId;
        private final VoucherOrderShardRouter.VoucherOrderShard shard;

        public OrderIdAllocation(long orderId, Long userId, VoucherOrderShardRouter.VoucherOrderShard shard) {
            this.orderId = orderId;
            this.userId = userId;
            this.shard = shard;
        }
    }
}
