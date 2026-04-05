## Recommendation

Implement the documented cache-observability slice in `CacheClient`: start with `增加缓存命中率统计` and `增加空值命中统计`.

This is the best next small, self-contained task after the already completed core-gap, follow-hardening, and feed-pagination fixes.

## Why This Item

- It is explicitly documented in `docs/hmdp-plus-checklist.md:52-58`.
- The same checklist later points back to `CacheClient` as the observability entry point in `docs/hmdp-plus-checklist.md:107-117`.
- `src/main/java/com/hmdp/utils/CacheClient.java:46-73` and `src/main/java/com/hmdp/utils/CacheClient.java:121-167` currently execute cache-hit, null-hit, and DB-fallback branches with no metrics, counters, or structured recording.
- `src/main/java/com/hmdp/utils/CacheClient.java` and `src/main/java/com/hmdp/utils/RedisConstants.java` are currently clean in `git status`, which keeps conflict risk lower than further work in already modified social-service files.
- The behavior is straightforward to unit-test with mocked `StringRedisTemplate` interactions; no live Redis, MQ, or database is required.

## Current Code Evidence

### 1. Pass-through cache has no hit or null-hit instrumentation

- `src/main/java/com/hmdp/utils/CacheClient.java:50-59`
- `src/main/java/com/hmdp/utils/CacheClient.java:63-72`

The method distinguishes:

- cached value hit
- cached empty-string/null-placeholder hit
- DB fallback miss then cache write

But it records none of them.

### 2. Mutex rebuild path also has no branch metrics

- `src/main/java/com/hmdp/utils/CacheClient.java:125-159`

This path similarly distinguishes cache hit, cached null placeholder, lock contention, DB fallback, and cache write, but exposes no counters.

### 3. Logical-expire path has no rebuild visibility

- `src/main/java/com/hmdp/utils/CacheClient.java:80-118`

Even a narrow first slice can at least record cache hit vs stale-hit/rebuild-trigger decisions without changing public APIs.

## Proposed Scope

Keep the implementation intentionally narrow:

1. Add lightweight cache metrics recording inside `CacheClient` only.
2. Cover these first counters:
   - cache value hit
   - cache null-placeholder hit
   - DB fallback/miss
3. Wire the counters into `queryWithPassThrough()` and `queryWithMutex()`.
4. Keep `queryWithLogicalExpire()` optional for this slice unless the implementer can add stale-hit tracking without widening scope.
5. Avoid new frameworks or external observability dependencies; use a small internal hook and existing Redis/string-template plumbing if persistence is needed.

## File Targets

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/test/java/com/hmdp/utils/CacheClientTest.java`

Optional only if named keys/constants help readability:

- `src/main/java/com/hmdp/utils/RedisConstants.java`

## Expected Test Impact

Add focused unit tests for:

- cached JSON value increments hit metrics and skips DB fallback
- cached empty placeholder increments null-hit metrics and skips DB fallback
- DB miss increments miss metrics and writes the placeholder/value as expected
- mutex path records the same branches without requiring a live Redis instance

This fits the existing repo test style that already mocks `StringRedisTemplate`, for example:

- `src/test/java/com/hmdp/service/impl/ShopTypeServiceImplTest.java`

## Why Not The Other Nearby Items

### Blog like-edge hardening

`BlogServiceImpl.likeBlog()` still has real edge-case gaps in `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java:96-119`, especially unauthenticated access and silent success on missing blog IDs.

But that work overlaps `BlogServiceImpl.java`, which is already modified in the current worktree by the feed-pagination task. Under the repo's multi-CLI safety rule, that raises collision risk for the next implementation slice.

### Seckill reliability and rate limiting

Both are important, but they require broader cross-cutting design and larger write sets across controllers, interceptors, Redis scripts, and background processing.

## Final Choice

Choose the `CacheClient` metrics slice next.

It is doc-backed, low-risk, testable with mocks, avoids external services, and keeps the write set concentrated in clean utility/test files.
