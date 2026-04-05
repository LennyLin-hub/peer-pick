## Recommendation

Implement the documented `统计接口命中率` slice for shop-detail reads in `ShopServiceImpl` next.

Keep it narrow: record best-effort request and hit/miss counters around `queryById()` only, without changing cache behavior or introducing new infrastructure.

## Why This Item

- The checklist still has `统计接口命中率` open in `docs/hmdp-plus-checklist.md:107-118`.
- The relevant file list in the same checklist section already points at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`.
- `ShopServiceImpl.queryById()` now has a clear two-branch shape after the completed logical-expire work:
  - warm logical-expire hit returns directly
  - cold start falls back to DB and seeds Redis
- That branch structure is already covered by focused unit tests in `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java`, so the next change is a small observability extension instead of a behavior refactor.
- This stays lower-risk than the remaining items like rate limiting, local cache, Bloom filter, message idempotence, or compensation tasks.

## Current Code Evidence

### 1. The checklist item is still open

- `docs/hmdp-plus-checklist.md:107-118`

The remaining observation items are:

- `统计热点 key`
- `统计接口命中率`
- `记录热点预热效果`

Among these, `统计接口命中率` has the clearest existing implementation seam in `ShopServiceImpl`.

### 2. `queryById()` already exposes the exact hit/miss branches to measure

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:45-60`

Current behavior is straightforward:

1. Call `cacheClient.queryWithLogicalExpire(...)`
2. If it returns a shop, respond immediately
3. Otherwise load from DB
4. If DB returns null, fail
5. If DB returns a shop, write a logical-expire payload and return success

That makes service-level hit-rate instrumentation a bounded follow-up instead of a speculative redesign.

### 3. Existing cache metrics do not close this checklist item by themselves

- `src/main/java/com/hmdp/utils/CacheClient.java:26-33`
- `src/main/java/com/hmdp/utils/CacheClient.java:64-106`

`CacheClient` now records cache request/hit/null-hit/miss/rebuild/lock-wait metrics, but it still does not tell you whether the public `queryById()` interface was satisfied by a warm logical-expire read versus a cold service fallback, nor does it capture the not-found result at the service boundary.

### 4. The test seam is already in place

- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:32-74`

The current test class already covers:

- logical-expire hit
- cold miss with logical-expire seed
- missing shop failure

That makes this task easy to implement with mocked Redis/hash operations and no external services.

## Proposed Scope

Keep the implementation intentionally small:

1. Add best-effort interface metrics inside `ShopServiceImpl` only.
2. Record at least:
   - requests
   - hits when `queryWithLogicalExpire(...)` returns a shop
   - misses when the method falls through to DB lookup
3. Optionally record a separate not-found counter if it keeps the write set limited to `ShopServiceImpl` and its tests.
4. Store counters in Redis hash form, following the same non-fatal metric style already used by `CacheClient`.
5. Do not add controller interceptors, dashboards, or cross-endpoint instrumentation in this slice.

## File Targets

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java`

Optional only if the implementer wants shared metric-key constants:

- `src/main/java/com/hmdp/utils/RedisConstants.java`

## Expected Tests

- warm logical-expire hit increments request and hit counters
- cold miss increments request and miss counters, then writes the logical-expire payload
- missing shop increments request and miss counters but does not write an invalid payload
- metric write failures remain swallowed and do not change `queryById()` behavior

## Why Not The Other Remaining Items

### `记录热点预热效果`

This is adjacent, but it is less concrete today. It benefits from first having a stable request/hit baseline at the `queryById()` interface so preheat effectiveness has something meaningful to compare against.

### `统计热点 key`

This is also doc-backed, but it immediately raises higher-cardinality metric design questions in `CacheClient` that are easier to get wrong than a single-endpoint hit-rate counter.

### Rate limiting

The entry rate-limiting checklist items are important, but they require new interceptor/config wiring across `MvcConfig`, `UserController`, and `VoucherOrderController`. That is a broader, riskier step.

### Local cache or Bloom filter

Both change cache behavior and correctness characteristics. They are materially larger than a pure observability slice.

### Message idempotence or compensation

Those are valid backlog items, but they expand into seckill-order semantics and persistence concerns rather than a small unit-testable service patch.

## Collision Note

`src/main/java/com/hmdp/service/impl/ShopServiceImpl.java` and `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java` are already dirty in the current worktree from the completed preheat and logical-expire work. The next executor should layer the change onto that WIP instead of assuming clean files.

## Final Choice

Choose the `ShopServiceImpl.queryById()` interface hit-rate metrics slice next.

It is still explicitly checklist-backed, stays low-risk, remains fully unit-testable with mocks, avoids external services, and is the smallest remaining task with a clear implementation seam in the current codebase.
