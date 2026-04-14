# IMPL-seckill-retry-contract

## Summary

Implemented a narrow seckill reliability slice in `VoucherOrderServiceImpl` to make lock-contention handling explicitly retryable instead of silently terminal.

## What Changed

- Extracted stream record handling into small seams:
  - `readNewOrderRecords()`
  - `readPendingOrderRecords()`
  - `processOrderRecord(...)`
  - `pauseBeforePendingRetry()`
- Introduced `RetryableOrderProcessingException` for order-processing states that should remain recoverable.
- Changed `handleVoucherOrder(...)` so a busy per-user order lock no longer returns normally. It now raises a retryable signal.
- Changed `createVoucherOrder(...)` so inner lock contention also uses the same retryable contract.
- Updated the main stream loop to:
  - acknowledge only terminally processed records
  - leave retryable records pending in the stream
- Updated the pending-list loop to:
  - stop acknowledging retryable records
  - back off once and exit, avoiding a tight loop on the same blocked record

## Why This Matters

Previously, a lock-contention path could return normally and still allow the surrounding stream loop to acknowledge the record. That created a loss window where Redis had already reserved the stock/user slot but the message could still disappear before durable order creation.

The new contract reduces that risk without widening scope into schema changes, outbox tables, dead-letter queues, or compensation jobs.

## Files

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest test`
- `mvn test`

## Remaining Follow-Up

- Add explicit compensation/reconciliation for reserved Redis state that never reaches a durable order row.
- Add durable retry/dead-letter bookkeeping if the stream-based design remains the long-term path.
