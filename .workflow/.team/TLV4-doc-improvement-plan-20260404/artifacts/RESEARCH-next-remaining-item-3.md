## Recommendation

Implement the remaining documented cache-observability slice for `统计缓存重建次数和耗时`, scoped to `CacheClient` rebuild paths first.

This is the best next small, self-contained task after the already completed core-gap, follow-hardening, feed-pagination, like-edge, and initial cache-metrics fixes.

## Why This Item

- The checklist still has `统计缓存重建次数和耗时` open in [docs/hmdp-plus-checklist.md](/home/chuan/project/backend/redis-hmdp/docs/hmdp-plus-checklist.md#L107).
- The upgrade plan explicitly calls for `缓存命中率和重建耗时统计` in [docs/hmdp-plus-upgrade-plan.md](/home/chuan/project/backend/redis-hmdp/docs/hmdp-plus-upgrade-plan.md#L79).
- [src/main/java/com/hmdp/utils/CacheClient.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/utils/CacheClient.java#L85) still performs synchronous and async cache rebuild work with no rebuild counter or duration recording.
- The initial observability slice only covered request/hit/null-hit/miss counters, as documented in [.workflow/.team/TLV4-doc-improvement-plan-20260404/artifacts/IMPL-cacheclient-observability.md](/home/chuan/project/backend/redis-hmdp/.workflow/.team/TLV4-doc-improvement-plan-20260404/artifacts/IMPL-cacheclient-observability.md).
- [src/test/java/com/hmdp/utils/CacheClientTest.java](/home/chuan/project/backend/redis-hmdp/src/test/java/com/hmdp/utils/CacheClientTest.java#L28) currently verifies hit/miss metrics only, so rebuild observability is a narrow extension of the existing test harness.

## Current Code Evidence

### 1. `queryWithLogicalExpire()` rebuilds in the background with no timing or count metrics

- [src/main/java/com/hmdp/utils/CacheClient.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/utils/CacheClient.java#L85)

When a logical-expire entry is stale, the method acquires the lock, submits async rebuild work, calls `dbFallback`, and rewrites the cache. None of those branches records that a rebuild happened or how long it took.

### 2. `queryWithMutex()` rebuilds after a miss with no rebuild observability

- [src/main/java/com/hmdp/utils/CacheClient.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/utils/CacheClient.java#L130)

The method already records `requests` and `misses`, but once it successfully acquires the lock and runs `dbFallback`, there is still no `rebuilds` counter and no duration measurement around the DB fallback plus cache write path.

### 3. Existing tests stop at hit/miss counters

- [src/test/java/com/hmdp/utils/CacheClientTest.java](/home/chuan/project/backend/redis-hmdp/src/test/java/com/hmdp/utils/CacheClientTest.java#L113)

The current test file covers pass-through and mutex request/hit/miss metrics, but nothing asserts rebuild-count or rebuild-duration recording, and nothing exercises the logical-expire rebuild branch.

## Proposed Scope

Keep the implementation intentionally narrow:

1. Add best-effort rebuild metrics helpers inside `CacheClient` only.
2. Record a rebuild count and rebuild duration for the `queryWithMutex()` miss-to-rebuild path.
3. Reuse the same helper in `queryWithLogicalExpire()` if it can be done without widening the write set beyond `CacheClient` and its tests.
4. Preserve current cache semantics and keep metrics failures non-fatal, matching the existing observability style.
5. Add focused unit tests using mocked Redis interactions and small test seams for time/executor control if needed.

## File Targets

- [src/main/java/com/hmdp/utils/CacheClient.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/utils/CacheClient.java)
- [src/test/java/com/hmdp/utils/CacheClientTest.java](/home/chuan/project/backend/redis-hmdp/src/test/java/com/hmdp/utils/CacheClientTest.java)

## Expected Tests

- mutex rebuild increments a `rebuilds` metric
- mutex rebuild records a non-negative duration metric
- logical-expire stale rebuild records the same metrics if that branch is included
- metrics failures remain swallowed and do not change cache behavior

## Why Not The Other Remaining Items

### Lock-wait observability

It is adjacent and valid, but it is slightly less self-contained because `queryWithMutex()` currently uses sleep-and-recursion. Measuring wait time cleanly will likely require extra seams around sleeping or retries.

### Blog publish / comments completion

Those checklist items are still open at the document level, but the remaining work is broader and less sharply bounded than the cache rebuild metrics slice. They are more likely to expand into multiple controller/service methods.

### Interface hit rate / preheat effectiveness

Those items likely need broader wiring in `ShopServiceImpl` or entry-point layers, so they are a worse fit for the next small write set.

## Collision Note

[src/main/java/com/hmdp/utils/CacheClient.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/utils/CacheClient.java) and [src/test/java/com/hmdp/utils/CacheClientTest.java](/home/chuan/project/backend/redis-hmdp/src/test/java/com/hmdp/utils/CacheClientTest.java) are already dirty in the current worktree. The next executor should layer the change onto the existing WIP instead of assuming those files are clean.

## Final Choice

Choose the `CacheClient` rebuild-count-and-duration observability slice next.

It is explicitly doc-backed, low-risk, unit-testable with mocks, avoids external services, and keeps the write set confined to one utility class plus its existing test file.
