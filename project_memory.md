# Project Memory

Last updated: 2026-04-09

## Current State

- The doc-driven improvement plan is still in progress, and the main regression loop is green after the Boot 3 / Java 17 / Jakarta migration.
- Latest verification: `mvn -Dmaven.repo.local=/tmp/m2repo test` passed for the migration, the existing retry-ledger / rate-limit slices, and the controller retry-ledger repair surface.
- Latest focused verification: `mvn -Dmaven.repo.local=/tmp/m2repo -Dtest=VoucherOrderServiceImplTest test` passed after adding a main-stream one-shot poll seam and a fallback-to-pending-list test.
- Latest focused verification also passed after adding the sharding-prep tests plus the initial order-state / message-idempotency tests.
- Current stable baseline includes the seckill recovery chain work:
  - retry-contract hardening
  - Redis reservation compensation
  - reservation tracking and reconciliation
  - Redis-backed retry ledger
  - retry-ledger query/clear helpers
  - replay/dead-letter entrypoints
  - retry-ledger operator idempotency
  - retry-ledger operator visibility endpoints
- Current stable baseline also includes entry rate limiting for:
  - login and verification code requests
  - seckill requests
  - blog publishing
  - blog comment publishing
  - whitelist bypass and per-rule threshold overrides via `hmdp.rate-limit`
- Current stable baseline also includes the full current cache hardening slice:
  - local shop cache
  - Bloom-style invalid-ID precheck
  - logical-expire default reads
  - cache preheat helper and preheat metrics
  - cache hotspot / hit / null-hit / miss / rebuild / lock-wait metrics
- Current stable baseline also includes the first sharding-prep increment:
  - userId-based shard contract for voucher orders
  - shard-aware voucher order ID allocation
  - repository boundary with dynamic table routing
  - initial same-database sharded DDL for voucher orders and reconciliation tables
- Current stable baseline now also includes the first explicit order-state / message-idempotency slice:
  - voucher order status enum for explicit initial state handling
  - processed-message marker for stream replay idempotency
  - processed-message skip path that acks already-resolved stream records
- The Spring Boot 3 / Java 17 / `jakarta` migration is complete:
  - `pom.xml` now targets Spring Boot `3.4.4`
  - Java is set to `17`
  - `javax.*` imports have been removed from `src/main/java` and `src/test/java`
  - MyBatis Plus now uses the Boot 3 starter plus the jsqlparser module
- Retry-ledger visibility now includes an operator/admin summary alias at `/voucher-order/admin/retry-ledger/summary` in addition to the existing summary endpoint, and the repair endpoints are now exposed through the controller layer.
- Voucher-order recovery now also has a lightweight Redis-backed message audit trail plus an operator runbook for replay, dead-letter, clear, and inspection flows.
- The latest wave-based backlog execution completed the audit-store slice and the recovery runbook slice; the follow-up service-hook and regression work is present in the worktree but still needs a shorter verification pass.
- The upgrade docs in `docs/` are now synchronized with the real code baseline instead of the earlier pre-implementation backlog snapshot.
- The workspace remains intentionally dirty with the latest recovery-related code, tests, and session updates.

## Progress Summary

- The repo is now on Spring Boot `3.4.4` and Java `17`, with the `javax.*` to `jakarta.*` migration complete.
- The main regression loop is green; full verification passed with `mvn -Dmaven.repo.local=/tmp/m2repo test`.
- The seckill recovery chain is already hardened with compensation, reconciliation, retry-ledger tracking, and operator repair endpoints, with controller-level delegation coverage in place for the repair actions.
- The first explicit order-state / message-idempotency slice is now in place for voucher orders, so replayed stream records can be skipped once they are already resolved.
- A voucher-order message audit trail has been added, so replay / dead-letter / reconcile actions can be inspected without relying on app logs alone.
- Entry rate limiting is in place for login, verification code, blog publishing, blog comments, and seckill paths, with whitelist and per-rule overrides in `application.yaml`.
- Shop cache hardening is also in place: local cache, Bloom-style invalid-ID filtering, logical-expire default reads, preheat helpers, and Redis-backed observability metrics are all present.
- The next major backlog item is to finish the message-reliability hardening loop around the new audit trail and then decide whether to keep extending Redis Stream or to plan a Kafka migration.

## Completed Work

- Fixed the core doc-validated gaps:
  - `VoucherOrderController.seckillVoucher()` no longer double-invokes the service.
  - `BlogController.saveBlog()` now delegates into the service layer.
  - `BlogCommentsController` is implemented instead of being empty.
  - `ShopTypeServiceImpl` handles Redis null/empty cache cases safely.
- Hardened social/blog flows:
  - `FollowServiceImpl` now guards unauthenticated/null/self-follow cases and keeps follow/unfollow idempotent.
  - `BlogServiceImpl.queryBlogOfFollow()` now returns consistent scroll results for empty/exhausted feeds.
  - `BlogServiceImpl.likeBlog()` now guards unauthenticated callers and missing blogs.
- Improved cache observability:
  - `CacheClient` now records request, hit, null-hit, miss, rebuild count, rebuild duration, and mutex lock-wait metrics.
  - Metrics are best-effort and do not break cache paths.
- Added hotspot key observability:
  - `CacheClient` now records shop cache hotspot frequency in `metrics:cache:hotspot`.
  - Hotspot tracking is enabled for shop cache reads only and remains best-effort.
- Expanded entry rate limiting:
  - `LoginRateLimitInterceptor` now supports IP/user whitelist bypass.
  - `LoginRateLimitInterceptor` now reads per-rule limit/window overrides from `hmdp.rate-limit`.
  - `MvcConfig` now injects the rate-limit properties bean into the interceptor.
  - Focused tests now cover whitelist bypass and configurable threshold overrides.
- Rate-limit configuration is now externalized in `application.yaml` for:
  - IP whitelist entries
  - login/code/content/seckill thresholds
  - separate IP and user limits for seckill requests
- Added an operator-facing retry-ledger summary alias:
  - `VoucherOrderController` now exposes `/voucher-order/admin/retry-ledger/summary`.
  - Controller delegation coverage now includes the alias path.
- Exposed the existing retry-ledger repair helpers through the controller layer:
  - `DELETE /voucher-order/retry-ledger/{orderId}` clears a retry-ledger entry.
  - `POST /voucher-order/retry-ledger/{orderId}/replay` replays a safe entry through the recovery flow.
  - `POST /voucher-order/retry-ledger/{orderId}/dead-letter` marks an unsafe entry as dead-letter.
  - Focused controller delegation coverage now includes the repair endpoints, and the latest focused verification passed.
- Added a package-private main-stream one-shot poll seam in `VoucherOrderServiceImpl` so the stream consumer's exception fallback into `handlePendingList()` can be tested directly.
- Added a focused regression test proving that a main-stream read failure falls back to pending-list handling.
- Added a Redis-backed voucher-order message audit store and a recovery runbook covering retry-ledger, replay, dead-letter, clear, and operator inspection.
- Completed the tech stack migration:
  - Spring Boot upgraded to `3.4.4`
  - Java upgraded to `17`
  - `javax.*` migrated to `jakarta.*`
  - MyBatis Plus upgraded to the Boot 3 starter and jsqlparser module
  - Redis, Redisson, and MySQL dependencies aligned with the new platform
- Improved shop cache behavior:
  - `ShopServiceImpl` now has a `saveShop2Redis()` preheat helper.
  - `ShopServiceImpl.queryById()` now uses logical-expire reads by default and seeds cold-start cache misses.
  - `ShopServiceImpl` now records query-by-id hit/miss metrics and preheat success/miss metrics.
- Improved shop cache behavior further:
  - `ShopServiceImpl` now has a lightweight in-process L1 cache for shop lookups.
  - Missing shop IDs are short-circuited with a short-lived local negative-cache entry.
  - Shop cache writes and updates keep the local cache aligned with Redis and the database.
- Added Bloom-style illegal ID precheck for shop reads:
  - `ShopServiceImpl.queryById()` rejects ids that fail the bitmap precheck before hitting local cache, Redis, or the database.
  - Existing shop ids are seeded into the bitmap on startup, and new shop saves add their ids to the filter.
  - The Bloom gate is best-effort and does not block startup or writes.
- Improved voucher order stream handling:
  - `VoucherOrderServiceImpl` now uses a single stream key consistently for read and ack.
  - A narrow test now covers the stream acknowledgment helper.
- Tightened seckill retry semantics:
  - `VoucherOrderServiceImpl` now treats user-order lock contention as a retryable condition instead of a terminal success path.
  - Main stream consumption no longer acknowledges retryable lock-contention records, so they remain recoverable through the pending list.
  - Pending-list replay now backs off and stops after a retryable contention hit, avoiding a tight retry loop against the same blocked record.
  - Focused tests now cover the non-ack retry path and the retryable lock-busy contract.
- Added seckill reservation compensation:
  - `VoucherOrderServiceImpl` now compensates Redis-side stock/user reservations when durable order creation fails after the stream message is consumed.
  - Compensation uses a dedicated Redis Lua script so releasing the user marker and restoring stock stay atomic.
  - If compensation itself fails, the message remains on the retryable path instead of being acknowledged as a terminal success.
  - Focused tests now cover compensated terminal failure, compensation failure fallback, and the compensation script invocation contract.
- Added seckill reservation tracking and reconciliation:
  - `seckill.lua` now records a lightweight pending-reservation tracker keyed by order id whenever Redis pre-reserves stock and the user marker.
  - `VoucherOrderServiceImpl` now clears that tracker on durable success or terminal compensation so normal orders do not accumulate stale recovery state.
  - `VoucherOrderServiceImpl` now includes a scheduled reconciliation pass that scans stale tracked reservations and compensates stranded Redis reservations when no durable order exists.
  - Focused tests now cover the Lua tracking arguments plus reconciliation success and reconciliation-failure retry behavior.
- Added seckill retry ledger bookkeeping:
  - `VoucherOrderServiceImpl` now writes retryable stream and reconciliation failures into a Redis-backed retry ledger keyed by order id.
  - Ledger entries persist order/user/voucher context, stage, reason, retry timestamps, and attempt count so stuck recovery cases are auditable.
  - Terminal success, terminal compensation, and terminal reconciliation cleanup now clear retry-ledger entries to avoid stale recovery records.
  - Focused tests now cover retry-ledger writes for retryable stream failures plus ledger cleanup on terminal outcomes.
- Added seckill retry-ledger recovery helpers:
  - `IVoucherOrderService` now exposes helper methods to query and clear retry-ledger entries by order id.
  - `VoucherOrderServiceImpl` now builds a retry-ledger snapshot with stage, reason, retry timing, attempt count, durable-order state, tracked-reservation state, and whether recovery is still pending.
  - Explicit ledger clearing is guarded so active recovery state cannot be removed too early.
  - Focused tests now cover snapshot query and safe clear behavior.
- Added seckill retry-ledger replay/dead-letter entrypoints:
  - `VoucherOrderServiceImpl` now supports replaying safe retry-ledger entries through the existing recovery flow.
  - Unsafe entries can be marked as `dead-letter` with an explicit reason and timestamp.
  - Focused tests now cover replayable entries, rejected replay, and dead-letter marking.
- Hardened retry-ledger operator idempotency:
  - clearing an already-cleared ledger entry is now a no-op success
  - replaying a cleared or already-dead-lettered entry is now a no-op instead of a duplicate transition
  - dead-letter transitions are stable on repeat calls and preserve the first terminal timestamp
  - dead-letter reasons are normalized so the prefix is not duplicated
- Focused regression coverage now includes repeat clear, repeat replay, and repeat dead-letter calls.
- Exposed retry-ledger visibility through `VoucherOrderController`:
  - `GET /voucher-order/retry-ledger/{orderId}` returns a single ledger entry snapshot
  - `GET /voucher-order/retry-ledger/summary` returns aggregate retry-ledger counts
- Focused controller delegation coverage now includes both retry-ledger endpoints.
- Closed the latest review-confirmed security gaps:
  - retry-ledger operator endpoints now require `OperatorAccessInterceptor` whitelist authorization
  - `LoginRateLimitInterceptor` now uses `request.getRemoteAddr()` instead of trusting `X-Forwarded-For`
- Expanded `LoginRateLimitInterceptor` to cover content publishing:
  - `POST /blog` is rate-limited per user
  - `POST /blog-comments` is rate-limited per user
- `MvcConfig` now registers the additional content-publishing rate-limit paths.
- Focused interceptor tests now cover blog publish and blog comment rejection paths.

## Verification Already Run

- `mvn test` passed after the latest recovery changes.
- Focused tests also passed during the work:
  - `mvn -Dtest=LoginRateLimitInterceptorTest test`
  - `mvn -Dtest=ShopServiceImplTest test`
  - `mvn -Dtest=VoucherOrderServiceImplTest test`
  - `mvn -Dtest=CacheClientTest test`
  - `mvn -Dtest=BlogServiceImplTest test`
  - `mvn -Dtest=FollowServiceImplTest test`
- `mvn -Dtest=ControllerDelegationTest test`
- `mvn -Dtest=LoginRateLimitInterceptorTest,ControllerDelegationTest test`
- Latest targeted result: `LoginRateLimitInterceptorTest,ControllerDelegationTest` passed with `14` tests run, `0` failures, `0` errors, `0` skipped.
- The latest wave-based backlog execution completed the audit-store slice and the runbook slice; the audit-hook regression verification still needs a smaller, faster test pass because the combined Maven run exceeded the session window.

## Remaining Task List

### Message Reliability Finish-Up

- `VoucherOrderServiceImpl` now has the audit store and runbook support, but the audit-hook regression path still needs a shorter verification pass in this workspace.
- The current processed-message marker is helpful, but the long-term decision is still open: continue hardening Redis Stream or move the message layer to Kafka.
- Message processing logs are still not fully standardized as a dedicated operational surface.

### Distributed Data Preparation

- The first sharding-prep increment is already in place, including the `userId` shard key, shard-aware order IDs, the routing repository boundary, and shard-suffixed order / reconcile DDL.
- The next question is whether to continue toward a fuller multi-datasource routing layer or keep the current same-database shard-ready setup as the end of this phase.
- If sharding continues, the next useful slice is shard-local consistency checks and tighter routing abstraction.

### Operational Enhancements

- 店铺 Top 买家、到券提醒、开抢前预通知和营销触达能力仍未落地。
- This remains P2 work and should stay behind the main reliability and data-planning path.

### Documentation / Runbook Follow-Up

- The initial runbook now exists, but it should be expanded with real operator examples and edge-case branches as recovery usage matures.

## Suggested Next Step

- First finish the message-reliability loop to a verifiable state, then decide Kafka vs Redis Stream; if the middleware stays, keep adding logs and audit-hook regression coverage.
