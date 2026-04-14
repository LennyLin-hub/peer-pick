## Scope Note

`RESEARCH-next-slice` was provided in the assignment, but it is not present in the active session task registry at `.workflow/.team/TLV4-doc-improvement-plan-20260404/tasks.json`. I did not modify `tasks.json` because it is already dirty and the task is absent there.

## Recommendation

Implement a narrow retry-ledger operator idempotency slice next.

Primary file targets:

- `src/main/java/com/hmdp/service/IVoucherOrderService.java`
- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

Recommended scope:

1. Keep the work inside the existing retry-ledger helper surface:
   - `clearRetryLedgerEntry(...)`
   - `replayRetryLedgerEntry(...)`
   - `markRetryLedgerDeadLetter(...)`
2. Make repeated operator calls stable and safe:
   - no duplicate dead-letter mutation when an entry is already dead-lettered
   - no misleading failure when replay/clear is retried against an entry that has already transitioned to a terminal safe state
   - preserve current guardrails for active recovery-pending entries
3. Add focused unit tests for repeated-call behavior, not new infrastructure.

## Why This Slice

The latest project memory explicitly says the next step should stay on the seckill recovery path with a small observability or idempotency slice, and it calls out retry/dead-letter/recovery idempotency as still open.

Doc and memory evidence:

- `project_memory.md:85-89`
- `docs/hmdp-plus-checklist.md:40-42`
- `docs/hmdp-plus-checklist.md:72`
- `docs/hmdp-plus-upgrade-plan.md:34-35`
- `docs/hmdp-plus-upgrade-plan.md:104`
- `docs/hmdp-plus-upgrade-plan.md:124`

Current implementation evidence:

- service helper surface already exists in `src/main/java/com/hmdp/service/IVoucherOrderService.java:21-27`
- current operator methods are already isolated in `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:469-576`
- current tests cover only first-call behavior, not repeated-call idempotency:
  - summary: `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java:298`
  - clear active recovery reject: `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java:380`
  - clear resolved ledger: `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java:421`
  - replay recoverable entry: `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java:457`
  - replay non-recoverable reject: `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java:504`
  - dead-letter update: `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java:537`

This is the smallest remaining slice that still advances the documented reliability goals without reopening the larger backlog areas.

## Ranking

### 1. Retry-ledger operator idempotency

Value: high
Risk: medium
Collision risk: medium

Why:

- directly aligned with the latest memory and remaining message-idempotency backlog
- limited to an existing service seam with existing focused unit tests
- no schema, controller, Lua, or infrastructure expansion required if kept narrow

Main risk:

- `VoucherOrderServiceImpl.java` and `VoucherOrderServiceImplTest.java` are currently dirty in the working tree, so this is not the lowest-overlap choice

### 2. Entry rate-limit generalization

Value: medium
Risk: medium
Collision risk: low

Candidate files:

- `src/main/java/com/hmdp/utils/LoginRateLimitInterceptor.java`
- `src/main/java/com/hmdp/config/MvcConfig.java`
- `src/test/java/com/hmdp/utils/LoginRateLimitInterceptorTest.java`

Why it is second:

- those files are clean and the checklist still marks rate limiting open at `docs/hmdp-plus-checklist.md:21-31`
- but the current implementation already covers the concrete login/code/seckill protections in `LoginRateLimitInterceptor.java:22-98` and `MvcConfig.java:24-25`
- the remaining work is more architectural than surgical: general rule modeling, interface-dimension semantics, possible whitelist/dynamic-threshold shape

### 3. Stream/message dedup beyond current retry ledger

Value: high
Risk: high
Collision risk: high

Candidate files:

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/main/resources/seckill.lua`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

Why it is third:

- it is clearly doc-backed, especially `docs/hmdp-plus-checklist.md:40` and `:72`
- but it overlaps the already-dirty seckill path and is materially broader than the operator-idempotency slice
- likely to require decisions about dedup key lifetime, replay semantics, and stream-vs-ledger responsibility boundaries

## Items Explicitly Removed From Consideration

### Shop preheat-effect metrics

Do not choose this now.

That older recommendation is outdated because `ShopServiceImpl` already contains:

- local shop cache
- Bloom-style shop id checks
- query hit/miss metrics
- preheat attempt/success/miss metrics

Evidence:

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:39-52`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:63-79`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:123-181`
- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:147-171`

## Exact Next-Step Suggestion

If continuity with the current recovery track matters more than avoiding dirty files, start with retry-ledger operator idempotency.

If strict no-overlap is the priority, take the rate-limit generalization slice instead.
