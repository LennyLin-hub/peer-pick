# IMPL-seckill-retry-replay-entry

## Summary

Implemented a narrow replay/dead-letter slice on top of the existing seckill retry ledger so stuck recovery entries can be replayed intentionally or marked terminal without widening into a new admin subsystem.

## What Changed

- Extended `IVoucherOrderService` with:
  - `replayRetryLedgerEntry(Long orderId)`
  - `markRetryLedgerDeadLetter(Long orderId)`
- Added replay handling in `VoucherOrderServiceImpl`:
  - reloads the retry-ledger snapshot
  - reuses `reconcileTrackedReservation(...)` when the entry still has active recovery work
  - clears the ledger immediately when the durable order already exists
  - refuses replay when the ledger no longer maps to a safe recovery path
- Added dead-letter handling in `VoucherOrderServiceImpl`:
  - only allows dead-lettering when no active Redis reservation recovery is still pending
  - updates the retry ledger to `stage=dead-letter`
  - stamps the ledger with a manual dead-letter reason and timestamp

## Why This Matters

The retry ledger was already durable and queryable, but it still lacked an explicit operational action path. This change turns the ledger into something an operator or test can act on safely:

- replay recoverable entries through the same reconciliation contract already used by scheduled recovery
- mark unresolved non-recoverable entries as dead-letter instead of silently leaving them ambiguous

## Files

- `src/main/java/com/hmdp/service/IVoucherOrderService.java`
- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest test`
- `mvn test`

## Remaining Follow-Up

- Expose retry-ledger replay/dead-letter state through an operator-facing query or metrics surface.
- Tighten idempotency for repeated recovery attempts if the stream-based design remains the long-term path.
