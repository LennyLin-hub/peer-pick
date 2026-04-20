package com.peerpick.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "peer-pick.sharding.voucher-order")
public class VoucherOrderShardingProperties {

    /**
     * 首个分片增量只做单库分表，默认准备 2 个物理表。
     */
    private int shardCount = 2;

    public int resolvedShardCount() {
        return Math.max(shardCount, 1);
    }
}
