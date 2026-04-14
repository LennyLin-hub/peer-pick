# IMPL-seckill-reconciliation-scan

## Summary

Implemented a narrow seckill reconciliation slice that tracks Redis-side reservations by order id and periodically repairs stale reservations when no durable order exists.

## What Changed

- Extended `seckill.lua` so a successful Redis reservation now also writes:
  - a pending order id entry into `seckill:reservation:pending`
  - a small detail record under `seckill:reservation:detail:{orderId}`
- Added tracked-reservation helpers in `VoucherOrderServiceImpl`:
  - `listTrackedReservationOrderIds(...)`
  - `loadTrackedReservation(...)`
  - `clearTrackedReservation(...)`
  - `reconcileTrackedReservation(...)`
- Added `reconcileStaleReservations()` as a scheduled recovery pass:
  - scans tracked reservations older than the safety window
  - clears the tracker when a durable order already exists
  - compensates the Redis reservation when no durable order exists but the Redis reservation is still present
  - keeps the tracker when compensation fails so the next pass can retry
- Cleared reservation tracking on terminal outcomes:
  - duplicate/already-durable order
  - successful order persistence
  - successful terminal compensation

## Why This Matters

The earlier retry and compensation work reduced loss windows during stream consumption, but the system still had no proactive way to find reservations that became stranded over time.

This change adds a lightweight Redis-native reconciliation path without introducing new database tables or a larger state-machine redesign.

## Files

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/main/resources/seckill.lua`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest test`
- `mvn test`

## Remaining Follow-Up

- Add durable retry/dead-letter bookkeeping for orders that still need manual recovery or audit trails.
- Consider a stronger reconciliation ledger if the stream-based design remains the long-term path.
