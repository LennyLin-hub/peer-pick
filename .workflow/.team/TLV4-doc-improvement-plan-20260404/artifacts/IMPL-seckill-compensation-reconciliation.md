# IMPL-seckill-compensation-reconciliation

## Summary

Implemented the next narrow seckill recovery slice in `VoucherOrderServiceImpl`: when a stream-driven order reaches the database stage but durable order creation fails, the service now compensates the Redis-side reservation instead of silently leaving stock and one-user-one-order markers stranded.

## What Changed

- Added `seckill_compensate.lua` to atomically:
  - remove the user from `seckill:order:{voucherId}`
  - restore `seckill:stock:{voucherId}` only when that reservation marker actually existed
- Added `releaseSeckillReservation(...)` and `compensateOrderReservation(...)` seams in `VoucherOrderServiceImpl`.
- Changed `createVoucherOrder(...)` so terminal durable-failure cases now compensate:
  - database stock deduction failure
  - runtime failure while persisting the order row
- Kept retryable semantics for recovery infrastructure failures:
  - if the compensation step itself fails, the code raises `RetryableOrderProcessingException`
  - the stream record therefore stays recoverable instead of being acknowledged
- Kept duplicate-order handling narrow:
  - `DuplicateKeyException` remains a tolerated idempotent outcome
  - only true durable failure paths trigger compensation

## Why This Matters

The prior retry-contract work prevented lock-contention cases from being acknowledged too early, but there was still a gap after the stream message had been consumed: if order persistence failed after Redis had already reserved stock and the user marker, the system could strand that reservation indefinitely.

This change closes that smaller but meaningful gap without introducing schema changes, outbox tables, or a larger state-machine redesign.

## Files

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/main/resources/seckill_compensate.lua`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest test`
- `mvn test`

## Remaining Follow-Up

- Add a reconciliation task for long-lived stock/order drift instead of relying only on inline compensation.
- Add durable retry/dead-letter bookkeeping if the stream-based seckill pipeline remains the long-term design.
