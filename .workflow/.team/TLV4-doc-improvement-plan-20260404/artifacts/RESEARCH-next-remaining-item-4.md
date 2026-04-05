## Recommendation

Implement the remaining documented cache-observability slice for lock wait time, scoped to `CacheClient.queryWithMutex()` first.

This is the best next small, self-contained task after the completed core-gap fixes, `FollowServiceImpl` hardening, `BlogServiceImpl` feed pagination normalization and like guards, and `CacheClient` hit/rebuild observability work.

## Why This Item

- The checklist still has `统计锁等待时间` open in `docs/hmdp-plus-checklist.md:107-113`.
- The current `CacheClient` already records requests, hits, misses, rebuild count, and rebuild duration, so lock-wait timing is the next adjacent observability slice instead of a new subsystem.
- `queryWithMutex()` still uses `Thread.sleep(50)` plus recursion on lock contention in `src/main/java/com/hmdp/utils/CacheClient.java:171-176`, but it records no contention count or wait duration.
- The existing `CacheClient` test harness already has a controllable time seam (`LongSupplier`) and mocked Redis interactions, so this can be unit-tested without external services.

## Current Code Evidence

### 1. Mutex contention exists but is not observable

`src/main/java/com/hmdp/utils/CacheClient.java:171-176` retries after a failed lock acquisition by sleeping for 50 ms and recursively re-entering `queryWithMutex()`. This is exactly the branch where lock wait accumulates today, but no metric is emitted for that wait.

### 2. Metrics infrastructure is already in place

`src/main/java/com/hmdp/utils/CacheClient.java:209-239` already contains best-effort metric helpers and Redis hash recording. Adding a lock-wait field is a narrow extension of the same pattern rather than a new architectural decision.

### 3. The broader cache items are materially larger

- `统计热点 key` would require a clearer definition of what constitutes a hot key and likely broader wiring than `CacheClient` alone.
- `统计接口命中率` points toward controller/interceptor-level instrumentation rather than a utility-only change.
- `记录热点预热效果` depends on a preheat workflow that does not exist yet.

## Proposed Scope

Keep the implementation intentionally small:

1. Add best-effort lock-wait metrics in `CacheClient` only.
2. Measure contention wait in `queryWithMutex()` across failed lock attempts before the eventual success or terminal return.
3. Reuse the existing metric key scheme under `metrics:cache:client`.
4. Preserve current cache behavior; metrics must remain non-fatal.
5. Add focused unit tests for contention and non-negative duration using the existing mocked Redis/time seams.

## File Targets

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/test/java/com/hmdp/utils/CacheClientTest.java`

## Expected Tests

- failed-then-successful mutex acquisition records a positive lock-wait metric
- contention metrics stay non-negative even if time moves backwards
- metric write failures remain swallowed and do not change cache behavior
- uncontended mutex rebuild does not overcount wait time

## Why Not The Other Remaining Items

### Local cache or Bloom filter

Both are valid checklist items, but each changes cache behavior and likely expands into `ShopServiceImpl`, configuration, and new dependency or lifecycle choices.

### Rate limiting

This is doc-backed but substantially broader. It needs new interception infrastructure plus controller coverage and is not the next smallest write set.

### Voucher order reliability or reconciliation

Those items remain important, but they touch a larger, already-dirty service with cross-cutting behavior and are less suitable as the next low-risk unit-testable slice.

## Collision Note

`src/main/java/com/hmdp/utils/CacheClient.java` and `src/test/java/com/hmdp/utils/CacheClientTest.java` are already dirty in the current worktree. The next executor should layer the change onto that WIP rather than assume a clean file state.

## Final Choice

Choose the `CacheClient` mutex lock-wait observability slice next.

It is explicitly checklist-backed, narrowly scoped, testable with mocks, avoids external services, and is the smallest remaining task adjacent to the recently completed cache metrics work.
