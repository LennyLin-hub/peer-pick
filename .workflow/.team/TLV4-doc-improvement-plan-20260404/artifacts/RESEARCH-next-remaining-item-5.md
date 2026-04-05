## Recommendation

Implement the documented shop-detail cache preheat helper in `ShopServiceImpl` as the next small, self-contained task.

Scope it to a narrow first slice: add a `saveShop2Redis(...)`-style helper that loads a shop, wraps it in `RedisData`, writes a logical-expire payload to Redis, and covers the behavior with focused unit tests.

## Why This Item

- The checklist still has `对商铺详情做缓存预热` open in `docs/hmdp-plus-checklist.md:53-58`.
- The README already gives a concrete repo-aligned implementation sketch and explicitly calls for unit-test-driven preheat work in `README.md:1130-1155`.
- `ShopServiceImpl.queryById()` still uses pass-through caching only in `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:51-68`; there is no preheat helper in the class today.
- This stays inside the shop/cache area without forcing the riskier follow-on step of switching the runtime default from pass-through to logical-expire reads.
- `ShopServiceImpl.java` is currently clean in the worktree, so the write set has lower collision risk than the already-dirty `BlogServiceImpl` and `CacheClient` files.

## Current Code Evidence

### 1. The preheat hook is still missing

`ShopServiceImpl` contains commented logical-expire usage but no method that writes a logical-expire shop payload into Redis:

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:57-63`

That means the documented preheat step is not yet represented in code.

### 2. The documentation is unusually concrete for this slice

The README shows the exact shape of the helper and test approach:

- `README.md:1130-1143`
- `README.md:1150-1154`

Compared with broader checklist items like local cache, Bloom filter, or interface hit-rate metrics, this task has much less ambiguity.

### 3. It is a natural precursor to the later logical-expire-default task

The same checklist section keeps `把逻辑过期与异步重建变成默认策略` open next to preheating in `docs/hmdp-plus-checklist.md:53-58`.

Adding the preheat helper first is the lower-risk enablement step before changing read-path behavior.

## Proposed Scope

Keep the implementation intentionally narrow:

1. Add a helper on `ShopServiceImpl` that loads one shop by id and writes a `RedisData` payload with logical expiration to `CACHE_SHOP_KEY + id`.
2. Keep it best-effort and side-effect free outside Redis writes; do not switch `queryById()` to logical-expire reads yet.
3. Add focused unit tests for:
   - shop found -> logical-expire payload is written
   - missing shop -> no invalid payload is written
   - expire duration is reflected in the stored `RedisData`
4. Avoid adding new infrastructure, schedulers, or startup preheat wiring in this slice.

## File Targets

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java`

Optional only if the implementer wants the helper exposed through the interface:

- `src/main/java/com/hmdp/service/IShopService.java`

## Expected Tests

- `saveShop2Redis()` writes `CACHE_SHOP_KEY + id`
- stored JSON deserializes to `RedisData` with a non-null `expireTime`
- stored payload contains the queried shop data
- missing shop skips Redis write or fails in a controlled way, depending on chosen contract

## Why Not The Other Remaining Items

### Service-level interface hit-rate metrics

This is still open in `docs/hmdp-plus-checklist.md:109-113`, but it needs a fresh metric taxonomy and broader decisions about which endpoints count as the hot-path surface. The preheat helper is more explicitly documented and less ambiguous.

### Switching `queryById()` to logical-expire by default

That item is valid, but it changes runtime behavior and is harder to validate safely without first having a deterministic preheat mechanism in place.

### Voucher-order pending-list recovery

It is doc-backed, but `VoucherOrderServiceImpl` is a larger behavioral surface with async processing, stream acknowledgements, and recovery loops. It is a worse fit for the next lowest-risk step.

### Local cache or Bloom filter

Both remain good backlog items, but each expands into new behavior, configuration, and correctness tradeoffs beyond a small helper-plus-test slice.

## Collision Note

`src/main/java/com/hmdp/service/impl/ShopServiceImpl.java` is currently clean in the worktree, and `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java` does not exist yet. That makes this recommendation safer for the next executor than continuing in already-dirty service files.

## Final Choice

Choose the `ShopServiceImpl` cache-preheat helper next.

It is directly documented, narrowly scoped, low risk, unit-testable without external services, and it unlocks the later logical-expire rollout without forcing that larger behavior change now.
