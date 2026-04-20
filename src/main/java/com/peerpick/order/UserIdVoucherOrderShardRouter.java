package com.peerpick.order;

import com.peerpick.config.VoucherOrderShardingProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserIdVoucherOrderShardRouter implements VoucherOrderShardRouter {

    private final VoucherOrderShardingProperties shardingProperties;

    @Override
    public VoucherOrderShard routeByUserId(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("voucher order route requires userId");
        }
        int shardCount = shardingProperties.resolvedShardCount();
        int shardIndex = (int) Math.floorMod(userId, (long) shardCount);
        String shardSuffix = String.format("%02d", shardIndex);
        return new VoucherOrderShard(
                shardCount,
                shardIndex,
                LOGICAL_ORDER_TABLE_NAME + "_" + shardSuffix,
                LOGICAL_RECONCILE_TABLE_NAME + "_" + shardSuffix
        );
    }
}
