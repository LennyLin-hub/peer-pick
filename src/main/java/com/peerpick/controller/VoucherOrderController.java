package com.peerpick.controller;


import com.peerpick.dto.Result;
import com.peerpick.service.IVoucherOrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.annotation.Resource;

/**
 * <p>
 *  前端控制器
 * </p>
 */
@Slf4j
@RestController
@RequestMapping("/voucher-order")
public class VoucherOrderController {

    @Resource
    private IVoucherOrderService voucherOrderService;

    @PostMapping("seckill/{id}")
    public Result seckillVoucher(@PathVariable("id") Long voucherId) {
        log.info("seckill voucher request, voucherId={}", voucherId);
        return voucherOrderService.seckillVoucher(voucherId);
    }

    @GetMapping("/retry-ledger/{orderId}")
    public Result queryRetryLedger(@PathVariable("orderId") Long orderId) {
        log.info("query retry ledger, orderId={}", orderId);
        return voucherOrderService.queryRetryLedger(orderId);
    }

    @GetMapping("/retry-ledger/summary")
    public Result queryRetryLedgerSummary() {
        log.info("query retry ledger summary");
        return voucherOrderService.queryRetryLedgerSummary();
    }

    @GetMapping("/retry-ledger/{orderId}/audit")
    public Result queryVoucherOrderMessageAuditTrail(@PathVariable("orderId") Long orderId) {
        log.info("query voucher order message audit trail, orderId={}", orderId);
        return voucherOrderService.queryVoucherOrderMessageAuditTrail(orderId);
    }

    @GetMapping("/admin/retry-ledger/summary")
    public Result queryRetryLedgerAdminSummary() {
        log.info("query retry ledger admin summary");
        return voucherOrderService.queryRetryLedgerSummary();
    }

    @DeleteMapping("/retry-ledger/{orderId}")
    public Result clearRetryLedgerEntry(@PathVariable("orderId") Long orderId) {
        log.info("clear retry ledger entry, orderId={}", orderId);
        return voucherOrderService.clearRetryLedgerEntry(orderId);
    }

    @PostMapping("/retry-ledger/{orderId}/replay")
    public Result replayRetryLedgerEntry(@PathVariable("orderId") Long orderId) {
        log.info("replay retry ledger entry, orderId={}", orderId);
        return voucherOrderService.replayRetryLedgerEntry(orderId);
    }

    @PostMapping("/retry-ledger/{orderId}/dead-letter")
    public Result markRetryLedgerDeadLetter(@PathVariable("orderId") Long orderId) {
        log.info("mark retry ledger dead letter, orderId={}", orderId);
        return voucherOrderService.markRetryLedgerDeadLetter(orderId);
    }
}
