# IMPL-retry-ledger-repair-endpoints

## Outcome

No source edit was applied in this run because the existing uncommitted worktree already contains the requested controller endpoints and focused delegation tests.

## Verified Scope

- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
  - `DELETE /voucher-order/retry-ledger/{orderId}` delegates to `clearRetryLedgerEntry(Long orderId)`
  - `POST /voucher-order/retry-ledger/{orderId}/replay` delegates to `replayRetryLedgerEntry(Long orderId)`
  - `POST /voucher-order/retry-ledger/{orderId}/dead-letter` delegates to `markRetryLedgerDeadLetter(Long orderId)`
- `src/test/java/com/hmdp/controller/ControllerDelegationTest.java`
  - contains focused controller delegation coverage for clear, replay, and dead-letter endpoints beside the existing retry-ledger query and summary tests

## Validation

- Command: `mvn -Dtest=ControllerDelegationTest test`
- Result: passed

## Notes

- This task conflicted with pre-existing uncommitted changes in the exact target files, so the run was limited to verification and session reporting.
