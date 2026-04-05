## Recommendation

Implement the documented `把逻辑过期与异步重建变成默认策略` slice for shop detail reads in `ShopServiceImpl` next.

Keep it narrow: switch only the `queryById()` shop-detail path toward logical-expire reads, but preserve cold-start behavior by seeding the logical-expire cache on a miss instead of returning a false "not found".

## Why This Item

- The checklist still has `把逻辑过期与异步重建变成默认策略` open at `docs/hmdp-plus-checklist.md:56`.
- The README documents the sequence explicitly: add `saveShop2Redis(...)` for preheat first, then use logical-expire for `queryById()` at `README.md:1130-1155` and `README.md:1208-1216`.
- `ShopServiceImpl` now has the preheat helper in place at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:65-74`, but `queryById()` still uses pass-through caching at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:47-49` and leaves the logical-expire path commented out at `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:55-57`.
- `CacheClient.queryWithLogicalExpire()` returns `null` when the logical-expire payload is absent at `src/main/java/com/hmdp/utils/CacheClient.java:101-106`, so the next implementation needs a small service-layer cold-start fallback instead of a blind one-line switch.
- `ShopServiceImplTest` already covers the new preheat helper and has a small isolated seam that can be extended for logical-expire-read tests at `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java:28-95`.

## Proposed Scope

Keep the implementation intentionally small:

1. Change only `ShopServiceImpl.queryById()` for shop details.
2. Read through `cacheClient.queryWithLogicalExpire(...)` first.
3. If the logical-expire key is absent, load the shop from DB, write it back through the existing logical-expire helper, and return it.
4. Preserve the current `店铺不存在` failure contract when the DB row is actually missing.
5. Do not add L1 local cache, Bloom filter support, or broader controller/interceptor metrics in this slice.

## File Targets

- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java`

## Expected Tests

- warm logical-expire entry returns cached shop without DB fallback
- cold miss loads the shop, writes a logical-expire payload, and returns the DB result
- missing shop returns a failure result and does not write an invalid payload
- existing preheat helper behavior remains unchanged

## Why Not The Other Remaining Items

### Local cache or Bloom filter

They are still valid checklist items, but each introduces new state-management and correctness tradeoffs across `CacheClient` and invalidation paths. That is a larger step than the remaining logical-expire-default slice.

### Interface hit-rate or preheat-effect metrics

Those checklist items are still open, but they are more ambiguous. The docs do not define a concrete metric shape, while the logical-expire-default task has direct README and checklist guidance.

### Blog publish-flow hardening

There is still room to tighten `BlogServiceImpl.saveBlog()`, but that is less explicitly documented than the shop-cache item and overlaps with files that already have broader social-flow changes in this worktree.

## Collision Note

`src/main/java/com/hmdp/service/impl/ShopServiceImpl.java` already has uncommitted changes from the completed preheat work, and `src/test/java/com/hmdp/service/impl/ShopServiceImplTest.java` is part of the same in-progress area. The next executor should layer the logical-expire-default change on top of that WIP instead of assuming a clean file state.

## Final Choice

Choose the `ShopServiceImpl.queryById()` logical-expire-default slice next.

It is the next direct follow-on from the completed preheat helper, explicitly backed by both the checklist and README, remains unit-testable without external services, and is lower risk than introducing new cache tiers or new infrastructure.
