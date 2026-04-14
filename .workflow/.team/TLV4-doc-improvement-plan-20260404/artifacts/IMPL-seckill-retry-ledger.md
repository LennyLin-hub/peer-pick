# IMPL-seckill-retry-ledger

## Summary

Implemented a narrow durable recovery slice in `VoucherOrderServiceImpl`: retryable seckill failures are now written to a Redis-backed retry ledger so recovery state survives beyond transient logs and can be inspected or cleared deterministically.

## What Changed

- Added a retry ledger in Redis:
  - sorted index: `seckill:retry:ledger`
  - detail records: `seckill:retry:detail:{orderId}`
- Retry-ledger entries now capture:
  - `orderId`
  - `userId`
  - `voucherId`
  - recovery `stage`
  - failure `reason`
  - `firstRetryAt`
  - `lastRetryAt`
  - `attempts`
- Main stream processing now records retry-ledger entries when `processOrderRecord(...)` hits a `RetryableOrderProcessingException`.
- Reconciliation now records retry-ledger entries when compensation cannot complete and the reservation must stay on the retry path.
- Terminal paths now clear retry-ledger entries:
  - successful durable order creation
  - terminal compensation after durable failure
  - reconciliation cleanup when drift is resolved or no longer actionable

## Why This Matters

The earlier retry, compensation, and reconciliation work made the seckill flow more recoverable, but retry state still lived mainly in transient message semantics and logs.

This change makes stuck or repeatedly failing orders auditable without widening scope into new tables, dead-letter queues, or a larger state-machine redesign.

## Files

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest test`
- `mvn test`

## Remaining Follow-Up

- Add a dead-letter or manual-recovery path on top of the retry ledger.
- Expose retry-ledger counts or summaries as metrics/log aggregation for easier operations visibility.
