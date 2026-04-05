## Recommendation

Implement the documented `记录热点预热效果` slice in `ShopServiceImpl` next.

Keep it narrow: add best-effort metrics around `saveShop2Redis()` and the corresponding warm/cold outcomes in `queryById()` for shops that were explicitly preheated. Do not change cache behavior, add new infrastructure, or expand into L1 cache/Bloom filter work.

## Why This Item

- The checklist still has `记录热点预热效果` open in `docs/hmdp-plus-checklist.md:107-118`.
- `ShopServiceImpl` already has both halves of the required seam in one file:
  - preheat write path in `saveShop2Redis()` at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:71-80`
  - warm-hit / cold-fallback read path in `queryById()` at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:49-69`
- The recent shop-query metrics work already introduced best-effort Redis-hash instrumentation in the same class at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:37-40` and `:86-104`, so this is an adjacent extension rather than a new subsystem.
- `ShopServiceImplTest` already covers the exact branches needed for this change:
  - warm logical-expire hit at `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:33-52`
  - cold miss with logical-expire seed at `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:54-71`
  - missing shop failure at `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:73-84`
  - preheat helper behavior at `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:86-125`
- No current code records whether a preheated shop later served a warm cache hit or still fell back to DB. A repo-wide search only finds the preheat helper and query metrics, not any preheat-effect bookkeeping.

## Current Code Evidence

### 1. The doc item is still explicitly open

- `docs/hmdp-plus-checklist.md:107-118`

In the remaining cache-observability block, only two items are still open after the completed work:

- `统计热点 key`
- `记录热点预热效果`

Of those two, preheat-effect tracking has the clearer existing implementation seam.

### 2. Preheat and read paths already exist in one service

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:49-80`

`queryById()` already distinguishes:

1. warm logical-expire hit
2. cold fallback to DB
3. missing-shop failure

`saveShop2Redis()` already performs the explicit preheat write. That gives a bounded place to attach effect metrics without touching `CacheClient`.

### 3. The local test seam is already present

- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:33-125`

The existing tests already isolate the relevant paths with mocked Redis/hash operations. Extending them for preheat-effect counters is smaller than introducing new integration-style coverage elsewhere.

## Proposed Scope

Keep the implementation intentionally small:

1. Add best-effort preheat-effect metrics inside `ShopServiceImpl` only.
2. Record at least:
   - preheat write attempts or successes in `saveShop2Redis()`
   - preheated warm hits when `queryById()` returns cached data for an explicitly preheated shop
   - preheated cold fallbacks when `queryById()` still has to hit DB for an explicitly preheated shop
3. Use lightweight Redis set/hash bookkeeping for "this id was preheated" only if it stays local to `ShopServiceImpl` and its tests.
4. Keep all metrics non-fatal, matching the existing best-effort style.
5. Do not broaden the slice into dashboards, TTL policy changes, local cache, or Bloom filter support.

## File Targets

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java`

Optional only if shared constants improve readability:

- `src/main/java/com/hmdp/utils/RedisConstants.java`

## Expected Tests

- `saveShop2Redis()` marks or counts a successful preheat write
- `saveShop2Redis()` skips preheat bookkeeping when the shop does not exist
- `queryById()` increments the preheated-hit metric on a warm hit for a preheated id
- `queryById()` increments the preheated-cold-fallback metric when a preheated id still falls through to DB
- metric or bookkeeping write failures remain swallowed and do not change query/preheat behavior

## Why Not The Other Remaining Items

### `统计热点 key`

This is still doc-backed, but it raises higher-cardinality metric-shape questions immediately. Deciding whether to count at the `CacheClient` key-prefix level, full Redis-key level, or shop-id level is easier to get wrong than a local preheat-effect counter in `ShopServiceImpl`.

### Entry rate limiting follow-up

The remaining rate-limit bullets are still open, but the current implementation is login/code-only in `src/main/java/com/hmdp/utils/LoginRateLimitInterceptor.java:17-76` and `src/main/java/com/hmdp/config/MvcConfig.java:32-37`. The next slice there likely needs rule generalization plus ordering decisions between the limiter and `RefreshTokenInterceptor` before user-scoped seckill limits are reliable, which makes it broader than this shop-only metrics patch.

### Local cache or Bloom filter

Both remain valid backlog items, but each changes cache behavior and correctness characteristics. They are materially larger than a pure observability slice.

### Message idempotence, compensation, or reconciliation

Those items are important, but they expand into seckill-order semantics, persistence, and recovery flows rather than a small unit-testable service patch.

## Collision Note

`src/main/java/com/hmdp/service/impl/ShopServiceImpl.java` and `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java` are already dirty in the current worktree from the recent shop-cache work. The next executor should layer this change onto that WIP instead of assuming clean files.

## Final Choice

Choose the `ShopServiceImpl` preheat-effect metrics slice next.

It is still explicitly checklist-backed, stays low-risk, remains fully unit-testable with mocks, avoids external services, and is the smallest remaining task with a clear implementation seam after the already completed shop-cache and cache-observability work.
