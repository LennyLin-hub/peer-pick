# Project Memory

Last updated: 2026-04-05

## Current State

- The doc-driven improvement plan is underway and the main regression loop is green.
- Latest full verification: `mvn test` passed successfully.
- The workspace is intentionally dirty with a mix of source, test, and doc changes that should be preserved.
- A later stream-ack retry experiment was intentionally rolled back at the user's request, so the stable state is the earlier seckill recovery + cache/rate-limit work.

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
- Improved shop cache behavior:
  - `ShopServiceImpl` now has a `saveShop2Redis()` preheat helper.
  - `ShopServiceImpl.queryById()` now uses logical-expire reads by default and seeds cold-start cache misses.
  - `ShopServiceImpl` now records query-by-id hit/miss metrics and preheat success/miss metrics.
- Improved voucher order stream handling:
  - `VoucherOrderServiceImpl` now uses a single stream key consistently for read and ack.
  - A narrow test now covers the stream acknowledgment helper.
- Added login anti-brush protection:
  - `LoginRateLimitInterceptor` limits `/user/code` and `/user/login`.
  - `MvcConfig` wires the interceptor into the request pipeline.
- Expanded rate limiting coverage:
  - `LoginRateLimitInterceptor` now applies stricter rules to `/voucher-order/seckill/{id}`.
  - Seckill requests are rate-limited by both IP and user when identity is available.
  - `RefreshTokenInterceptor` runs before the rate limiter so user-scoped seckill throttling is reliable.
- Improved shop cache behavior further:
  - `ShopServiceImpl` now uses a lightweight in-process L1 cache for shop lookups.
  - Missing shop IDs are short-circuited with a short-lived negative cache entry.
  - Shop cache writes and updates now keep the local cache aligned with Redis and the database.
- Added Bloom-style illegal ID precheck for shop reads:
  - `ShopServiceImpl.queryById()` now rejects ids that fail the Redis bitmap precheck before hitting local cache, Redis, or the database.
  - Existing shop ids are seeded into the bitmap on startup, and new shop saves add their ids to the filter.
  - The Bloom gate is best-effort and keeps startup/query paths resilient.

## Verification Already Run

- `mvn test` passed after the latest changes.
- Focused tests also passed during the work:
  - `mvn -Dtest=LoginRateLimitInterceptorTest test`
  - `mvn -Dtest=ShopServiceImplTest test`
  - `mvn -Dtest=VoucherOrderServiceImplTest test`
  - `mvn -Dtest=CacheClientTest test`
  - `mvn -Dtest=BlogServiceImplTest test`
  - `mvn -Dtest=FollowServiceImplTest test`

## Remaining Task List

- `VoucherOrderServiceImpl`
  - Finish the broader seckill reliability/recovery work from the upgrade plan.
  - Pending areas include compensation, reconciliation, and a safer retry policy for lock contention / message recovery beyond the current stream handling.
- `Rate limiting`
  - Expand the anti-brush work beyond `/user/code` and `/user/login` if you want full entry throttling across more sensitive endpoints.
- `Cache hardening`
  - The lightweight local cache and Bloom-style illegal ID precheck are done.
  - Hotspot key tracking is now done.
  - Deeper cache observability remains if you want to continue this thread.
- `消息可靠性`
  - Pending list recovery, idempotency, retry, and dead-letter/recovery flows remain if you want to continue the stream-based design.
- `分库分表准备`
  - Sharding key design, global ID routing, and table split prep remain open.
- `运营能力`
  - The marketing/notification/Top buyer style features are still untouched.
- `Docs hygiene`
  - `README.md` and the upgrade docs were touched during the work; review them once the code changes settle.

## Suggested Next Step

- Resume message reliability or seckill recovery from the last stable checkpoint, using a clearer retry contract before changing ack behavior again.
- The cache hardening slice is now in a better place, so the next meaningful risk reduction is the queue/recovery path.
