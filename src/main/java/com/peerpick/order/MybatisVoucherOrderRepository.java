package com.peerpick.order;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.peerpick.entity.VoucherOrder;
import com.peerpick.mapper.VoucherOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.function.Supplier;

@Repository
@RequiredArgsConstructor
public class MybatisVoucherOrderRepository implements VoucherOrderRepository {

    private final VoucherOrderMapper voucherOrderMapper;
    private final VoucherOrderShardRouter voucherOrderShardRouter;

    @Override
    public long countByUserIdAndVoucherId(Long userId, Long voucherId) {
        return withUserShard(userId, () -> {
            Long count = voucherOrderMapper.selectCount(new LambdaQueryWrapper<VoucherOrder>()
                    .eq(VoucherOrder::getUserId, userId)
                    .eq(VoucherOrder::getVoucherId, voucherId));
            return count == null ? 0L : count;
        });
    }

    @Override
    public void save(VoucherOrder voucherOrder) {
        VoucherOrderRoutingContext.runWithShard(voucherOrderShardRouter.routeByUserId(voucherOrder.getUserId()),
                () -> voucherOrderMapper.insert(voucherOrder));
    }

    @Override
    public VoucherOrder findById(Long orderId, Long userId) {
        return withUserShard(userId, () -> voucherOrderMapper.selectById(orderId));
    }

    private <T> T withUserShard(Long userId, Supplier<T> supplier) {
        return VoucherOrderRoutingContext.withShard(voucherOrderShardRouter.routeByUserId(userId), supplier);
    }
}
