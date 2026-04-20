package com.peerpick.service;

import com.peerpick.dto.Result;
import com.peerpick.entity.VoucherOrder;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 */
public interface IVoucherOrderService extends IService<VoucherOrder> {

    Result seckillVoucher(Long voucherId);

    void createVoucherOrder(VoucherOrder voucherOrder);

    Result queryRetryLedger(Long orderId);

    Result queryRetryLedgerSummary();

    Result queryVoucherOrderMessageAuditTrail(Long orderId);

    Result clearRetryLedgerEntry(Long orderId);

    Result replayRetryLedgerEntry(Long orderId);

    Result markRetryLedgerDeadLetter(Long orderId);
}
