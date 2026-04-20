package com.peerpick.order;

import com.peerpick.config.VoucherOrderShardingProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserIdVoucherOrderShardRouterTest {

    @Test
    void routeByUserIdUsesUserIdAsDeterministicShardKey() {
        VoucherOrderShardingProperties properties = new VoucherOrderShardingProperties();
        properties.setShardCount(4);
        UserIdVoucherOrderShardRouter router = new UserIdVoucherOrderShardRouter(properties);

        VoucherOrderShardRouter.VoucherOrderShard shard = router.routeByUserId(11L);

        assertEquals(4, shard.getShardCount());
        assertEquals(3, shard.getShardIndex());
        assertEquals("tb_voucher_order_03", shard.getOrderTableName());
        assertEquals("tb_voucher_order_reconcile_03", shard.getReconcileTableName());
    }

    @Test
    void routeByUserIdRejectsMissingUserId() {
        VoucherOrderShardingProperties properties = new VoucherOrderShardingProperties();
        UserIdVoucherOrderShardRouter router = new UserIdVoucherOrderShardRouter(properties);

        assertThrows(IllegalArgumentException.class, () -> router.routeByUserId(null));
    }
}
