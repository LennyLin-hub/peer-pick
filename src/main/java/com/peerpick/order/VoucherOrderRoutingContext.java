package com.peerpick.order;

import java.util.function.Supplier;

public final class VoucherOrderRoutingContext {

    private static final ThreadLocal<VoucherOrderShardRouter.VoucherOrderShard> CURRENT_SHARD = new ThreadLocal<>();

    private VoucherOrderRoutingContext() {
    }

    public static <T> T withShard(VoucherOrderShardRouter.VoucherOrderShard shard, Supplier<T> supplier) {
        CURRENT_SHARD.set(shard);
        try {
            return supplier.get();
        } finally {
            CURRENT_SHARD.remove();
        }
    }

    public static void runWithShard(VoucherOrderShardRouter.VoucherOrderShard shard, Runnable runnable) {
        CURRENT_SHARD.set(shard);
        try {
            runnable.run();
        } finally {
            CURRENT_SHARD.remove();
        }
    }

    public static String resolveTableName(String logicalTableName) {
        VoucherOrderShardRouter.VoucherOrderShard shard = CURRENT_SHARD.get();
        if (shard == null) {
            return logicalTableName;
        }
        return shard.resolveTableName(logicalTableName);
    }
}
