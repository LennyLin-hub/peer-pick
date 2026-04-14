# IMPL-seckill-retry-recovery-helper

## Summary

Added a small service-level helper around the seckill retry ledger so recovery entries can be inspected and cleared safely by order id.

## What Changed

- Extended `IVoucherOrderService` with:
  - `queryRetryLedger(Long orderId)`
  - `clearRetryLedgerEntry(Long orderId)`
- Added retry-ledger snapshot loading in `VoucherOrderServiceImpl`:
  - parses stored retry metadata from `seckill:retry:detail:{orderId}`
  - includes order/user/voucher ids, stage, reason, first/last retry times, and attempts
  - derives recovery state from durable-order existence, tracked reservation presence, and Redis reservation presence
- Added guarded ledger clearing:
  - refuses to clear entries that still have active recovery work pending
  - allows clearing resolved entries deterministically

## Why This Matters

The retry ledger was already durable, but it was still mostly passive state. The new helper makes it operable without introducing a new admin controller or schema:

- stuck entries can be inspected by order id
- resolved entries can be cleared explicitly
- active recovery entries are protected from accidental cleanup

## Files

- `src/main/java/com/hmdp/service/IVoucherOrderService.java`
- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest test`

## Remaining Follow-Up

- Add a dead-letter or replay entrypoint on top of the retry ledger.
- Expose ledger summaries or metrics if operators need broader recovery visibility.
