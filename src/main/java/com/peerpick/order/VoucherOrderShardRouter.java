package com.peerpick.order;

import lombok.Getter;

public interface VoucherOrderShardRouter {

    String LOGICAL_ORDER_TABLE_NAME = "tb_voucher_order";
    String LOGICAL_RECONCILE_TABLE_NAME = "tb_voucher_order_reconcile";

    VoucherOrderShard routeByUserId(Long userId);

    @Getter
    final class VoucherOrderShard {
        private final int shardCount;
        private final int shardIndex;
        private final String orderTableName;
        private final String reconcileTableName;

        public VoucherOrderShard(int shardCount, int shardIndex, String orderTableName, String reconcileTableName) {
            this.shardCount = shardCount;
            this.shardIndex = shardIndex;
            this.orderTableName = orderTableName;
            this.reconcileTableName = reconcileTableName;
        }

        public String resolveTableName(String logicalTableName) {
            if (LOGICAL_ORDER_TABLE_NAME.equals(logicalTableName)) {
                return orderTableName;
            }
            if (LOGICAL_RECONCILE_TABLE_NAME.equals(logicalTableName)) {
                return reconcileTableName;
            }
            return logicalTableName;
        }
    }
}
