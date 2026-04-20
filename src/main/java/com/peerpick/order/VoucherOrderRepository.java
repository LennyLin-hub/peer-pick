package com.peerpick.order;

import com.peerpick.entity.VoucherOrder;

public interface VoucherOrderRepository {

    long countByUserIdAndVoucherId(Long userId, Long voucherId);

    void save(VoucherOrder voucherOrder);

    VoucherOrder findById(Long orderId, Long userId);
}
