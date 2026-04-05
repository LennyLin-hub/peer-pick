## Recommendation

Implement the documented Redis Stream `pending list` recovery hardening in `VoucherOrderServiceImpl` next.

Keep it narrow: make the stream/group/consumer identifiers consistent across read and ack paths, then add focused unit tests around normal consumption and pending-list replay behavior.

## Why This Item

- The checklist still has both `对 pending 消息和失败消息做恢复` and `如果继续使用 Redis Stream，补 pending list 恢复` open in `docs/hmdp-plus-checklist.md`.
- The upgrade plan keeps the same area open under both `秒杀链路可靠性` and `消息可靠性`, explicitly calling out `pending list 恢复`.
- The current implementation already has the recovery loop, so this is a hardening task instead of a brand-new subsystem.
- The current code does not use consistent stream identifiers: reads use `stream.orders`, but both ack calls target `s1`. The Lua producer also writes to `stream.orders`, so the recovery path is not aligned end-to-end.
- `VoucherOrderServiceImpl.java` is currently clean in the worktree, which lowers collision risk compared with the already-dirty cache and shop files.

## Current Code Evidence

### 1. The docs explicitly keep pending recovery open

- `docs/hmdp-plus-checklist.md:38-43`
- `docs/hmdp-plus-checklist.md:68-74`
- `docs/hmdp-plus-upgrade-plan.md:96-130`

### 2. The producer writes to `stream.orders`

`src/main/resources/seckill.lua:22-23` writes voucher-order messages into `stream.orders`.

### 3. The consumer reads `stream.orders` but acknowledges a different stream

- normal read path:
  - `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:76-80`
  - `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:93-94`
- pending replay path:
  - `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:121-125`
  - `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:138-139`

Both ack calls currently use `s1`, while reads use `stream.orders`.

### 4. The README already describes the exact recovery shape

- `README.md:4272-4345`
- `README.md:4453-4525`

The implementation already follows this shape structurally, which keeps the next fix small and well-bounded.

## Proposed Scope

Keep the implementation intentionally small:

1. Introduce shared constants or fields for stream name, group name, and consumer name inside `VoucherOrderServiceImpl`.
2. Use the same stream/group identifiers for:
   - main `XREADGROUP`
   - pending-list `XREADGROUP`
   - both `XACK` calls
3. Extract or expose just enough seams to unit-test:
   - a normal message gets acknowledged on the correct stream/group
   - an exception in the main loop falls through to pending-list handling
   - pending-list replay acknowledges recovered messages on the correct stream/group
   - empty pending-list exits without extra work
4. Do not expand into outbox, dead-letter, compensation tasks, or state-machine work in this slice.

## File Targets

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Expected Tests

- main consume path reads from `stream.orders` and acknowledges `stream.orders` + group
- pending-list replay reads from offset `0` and acknowledges the same stream/group
- empty read result continues or exits as expected without calling order creation
- processing exception triggers pending-list replay

## Why Not The Other Remaining Items

### Cache local-L1 or Bloom filter

They are still valid checklist items, but both introduce new invalidation or false-positive tradeoffs and overlap already-dirty cache/shop files. That is a larger and riskier next slice than stream recovery hardening.

### Interface hit-rate metrics or preheat-effect metrics

Those items are still open at the document level, but the metric shape is less concrete than the Redis Stream recovery flow. They also spread into broader interception or observability design decisions.

### Entry rate limiting

That work is important, but it requires new cross-cutting infrastructure in config and controllers. It is not the next smallest unit-testable write set.

## Final Choice

Choose the `VoucherOrderServiceImpl` pending-list recovery hardening slice next.

It is explicitly documented, small enough to keep self-contained, avoids external services in tests, and fixes a concrete stream-alignment bug in a currently clean file.
