# IMPL-retry-ledger-idempotency

## Summary

- Hardened retry-ledger operator entrypoints in `VoucherOrderServiceImpl` so repeated operator calls avoid duplicate mutations where the ledger is already terminal.
- Kept active recovery protection unchanged: entries with live Redis reservation recovery still fail clear/dead-letter operations and still require replay or compensation first.

## Changes

- `clearRetryLedgerEntry(...)`
  - treats already-cleared ledger entries as successful no-ops
  - still blocks active recovery entries
  - cleans stray sorted-set tracking when detail data is already gone
- `replayRetryLedgerEntry(...)`
  - treats already-cleared entries as successful no-ops
  - treats already dead-lettered entries as successful no-ops
  - still fails when the ledger is in an inconsistent tracked-without-detail state or when recovery is still pending after replay
- `markRetryLedgerDeadLetter(...)`
  - treats already-cleared entries as successful no-ops
  - treats already dead-lettered entries as successful no-ops
  - preserves current failure behavior for active recovery and durable-order-present states
- `recordRetryDeadLetter(...)`
  - avoids prefixing `人工转入死信` multiple times
  - preserves the first `deadLetterAt` timestamp via `putIfAbsent`

## Tests

- Added focused unit coverage for:
  - clear on already-cleared ledger
  - replay on already-cleared ledger
  - repeated dead-letter requests remaining no-op after the first transition
- Verification:
  - `mvn -Dtest=VoucherOrderServiceImplTest test`
  - Passed on `2026-04-06T01:51:36+08:00`
