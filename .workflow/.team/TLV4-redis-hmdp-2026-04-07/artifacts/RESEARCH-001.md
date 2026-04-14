# RESEARCH-001 Remaining Work Analysis

## Session Note

- Requested session path `TLV4-redis-hmdp-2026-04-07` did not exist at start.
- The live repo workflow session is `.workflow/.team/TLV4-doc-improvement-plan-20260404/`, and that session plus the current dirty worktree were used as the effective source of truth.
- `project_memory.md` is partially stale: it still lists retry-ledger visibility follow-ups that are already implemented in the current WIP.

## Completed Items

### Repo gap fixes from `docs/hmdp-plus-checklist.md` / `当前仓库中值得优先修正的点`

- `BlogController.saveBlog()` delegation is complete.
- `VoucherOrderController.seckillVoucher()` no longer double-calls the service.
- `BlogCommentsController` is implemented.
- `ShopTypeServiceImpl` null/empty cache handling is complete.

Evidence:

- `project_memory.md` / `Completed Work`
- `src/test/java/com/hmdp/controller/ControllerDelegationTest.java`

### Social and edge-hardening from `docs/hmdp-plus-checklist.md` / `10. 探店与社交增强`

- `BlogServiceImpl.likeBlog()` now guards unauthenticated and missing-blog cases.
- `FollowServiceImpl` follow/unfollow edge handling is hardened.
- Feed scroll behavior was stabilized earlier per memory.

Evidence:

- `project_memory.md` / `Completed Work`
- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java`

### Cache upgrade from `docs/hmdp-plus-checklist.md` / `4. 缓存体系升级`

- Local shop cache is present.
- Bloom-style invalid-id filtering is present.
- Shop preheat helper is present.
- Logical-expire reads are the default shop path.
- Cache hit/null-hit/miss/rebuild/lock-wait metrics are present.
- Hotspot key metrics and shop query/preheat metrics are present.

Evidence:

- `project_memory.md` / `Completed Work`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/main/java/com/hmdp/utils/CacheClient.java`

### Entry rate limiting from `docs/hmdp-plus-checklist.md` / `2. 入口限流`

- The core checklist items are effectively done:
  - unified interceptor component
  - per-IP and per-user rules
  - stricter seckill thresholds
  - login/code anti-brush protection
  - explicit reject reason and rejection logging
- Coverage also includes blog publish and blog comment publishing.

Evidence:

- `project_memory.md` / `Current State`
- `src/main/java/com/hmdp/config/MvcConfig.java`
- `src/main/java/com/hmdp/utils/LoginRateLimitInterceptor.java`
- `src/test/java/com/hmdp/utils/LoginRateLimitInterceptorTest.java`

### Seckill recovery and retry-ledger work from `docs/hmdp-plus-checklist.md` / `3. 秒杀可靠性闭环`

- Pending-list recovery is implemented.
- Durable-order failure compensation is implemented.
- Redis reservation tracking and scheduled reconciliation are implemented.
- Retry-ledger persistence, detail query, aggregate summary, replay/dead-letter/clear helpers, and operator idempotency are implemented.

Evidence:

- `project_memory.md` / `Completed Work`
- `.workflow/.team/TLV4-doc-improvement-plan-20260404/artifacts/IMPL-seckill-retry-ledger-summary.md`
- `.workflow/.team/TLV4-doc-improvement-plan-20260404/artifacts/IMPL-retry-ledger-idempotency.md`
- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`

## Remaining Items

### Still clearly open

- `docs/hmdp-plus-checklist.md` / `1. 技术栈升级`
  - Spring Boot 3.x
  - Java 17+
  - `javax.* -> jakarta.*`
  - dependency upgrades
  - compatibility verification
- `docs/hmdp-plus-checklist.md` / `6. 分库分表准备`
  - sharding preparation is untouched
- `docs/hmdp-plus-checklist.md` / `9. 运营能力`
  - buyer stats, reminders, pre-notice, marketing triggers are untouched

Evidence:

- `pom.xml`
- `docs/hmdp-plus-checklist.md`
- `docs/hmdp-plus-upgrade-plan.md` / `推荐实施顺序` and `目标能力拆解`

### Partially open after the current WIP

- `docs/hmdp-plus-upgrade-plan.md` / `1. 入口限流`
  - dynamic thresholds and whitelist are not present
- `docs/hmdp-plus-checklist.md` / `3. 秒杀可靠性闭环`
  - no explicit durable order-state machine
  - no explicit event dedup key layer beyond the current retry/replay safeguards
  - no broader stock-vs-order consistency audit beyond reservation reconciliation
- `docs/hmdp-plus-checklist.md` / `5. 消息可靠性` and `7. 故障恢复与对账`
  - long-term Redis Stream vs Kafka decision is still open
  - operator-facing repair surface is incomplete at the controller layer
  - recovery documentation/manual operation guidance is still open

Evidence:

- `project_memory.md` / `Remaining Task List`
- `docs/hmdp-plus-upgrade-plan.md` / `3. 秒杀链路可靠性`, `4. 消息可靠性`, `6. 故障闭环`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/main/java/com/hmdp/service/IVoucherOrderService.java`

## Next Smallest Concrete Task

Implement a minimal operator-facing controller surface for the retry-ledger recovery helpers that already exist in the service layer.

### Why this is the next smallest slice

- The service methods already exist:
  - `clearRetryLedgerEntry(Long orderId)`
  - `replayRetryLedgerEntry(Long orderId)`
  - `markRetryLedgerDeadLetter(Long orderId)`
- The docs still call for compensation/manual-repair style entrypoints.
- This avoids reopening the larger seckill core or the Boot 3 migration.
- The test surface is narrow and already patterned by `ControllerDelegationTest`.

### Concrete work items

1. Add `DELETE /voucher-order/retry-ledger/{orderId}` -> `clearRetryLedgerEntry(...)`
2. Add `POST /voucher-order/retry-ledger/{orderId}/replay` -> `replayRetryLedgerEntry(...)`
3. Add `POST /voucher-order/retry-ledger/{orderId}/dead-letter` -> `markRetryLedgerDeadLetter(...)`
4. Add controller delegation tests beside the existing retry-ledger query/summary tests

Primary files:

- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/test/java/com/hmdp/controller/ControllerDelegationTest.java`

### Caveat

- This is the smallest code slice, but it does not solve admin authorization. If exposing repair actions to ordinary logged-in users is unacceptable, the next-lowest-risk alternative is externalizing rate-limit thresholds plus a whitelist hook in `LoginRateLimitInterceptor`.

## Prioritized Follow-on Queue

1. Operator-facing retry-ledger repair endpoints
2. Rate-limit config externalization plus whitelist/dynamic-threshold hook
3. Seckill/message dedup key and broader consistency audit
4. Tech stack migration spike for Boot 3 / Java 17 / `jakarta`
5. Sharding and operations backlog
