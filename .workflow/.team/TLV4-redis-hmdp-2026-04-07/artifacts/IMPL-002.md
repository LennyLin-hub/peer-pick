# IMPL-002 Retry Ledger Replay/Dead-Letter Guardrails

## Summary

- Audited the existing voucher-order retry-ledger replay/dead-letter flow in `VoucherOrderServiceImpl`.
- Confirmed the service already blocks the targeted edge cases:
  - replaying a `dead-letter` entry returns success without mutating state
  - dead-lettering an already-cleared entry is a no-op when the ledger is no longer tracked
  - `deadLetterAt` is preserved on repeated dead-letter requests via `putIfAbsent(...)`
- Implemented the smallest missing slice at the controller layer:
  - `DELETE /voucher-order/retry-ledger/{orderId}`
  - `POST /voucher-order/retry-ledger/{orderId}/replay`
  - `POST /voucher-order/retry-ledger/{orderId}/dead-letter`
- Added focused controller delegation tests for those endpoints.
- Added two focused service assertions to lock in the audited guardrails:
  - replaying a dead-letter entry remains a no-op
  - dead-lettering an already-cleared, untracked ledger remains a no-op

## Evidence

- Service guardrails:
  - `VoucherOrderServiceImpl.replayRetryLedgerEntry(...)` returns `Result.ok()` for dead-letter entries.
  - `VoucherOrderServiceImpl.markRetryLedgerDeadLetter(...)` returns `Result.ok()` for missing-untracked or already-dead-letter entries.
  - `VoucherOrderServiceImpl.recordRetryDeadLetter(...)` uses `putIfAbsent(detailKey, "deadLetterAt", now)`.
- Existing focused tests already cover the guardrails in `VoucherOrderServiceImplTest`.

## Files

- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/test/java/com/hmdp/controller/ControllerDelegationTest.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Verification

- `mvn -Dtest=VoucherOrderServiceImplTest,ControllerDelegationTest test`
