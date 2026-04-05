## Summary

Added low-risk hotspot key observability to `CacheClient` for shop cache reads without changing cache semantics.

## Changes

- Added a dedicated Redis hash key `metrics:cache:hotspot` for per-key frequency counts.
- Recorded hotspot increments for shop cache access in:
  - `queryWithPassThrough()`
  - `queryWithMutex()`
  - `queryWithLogicalExpire()`
- Limited tracking to `cache:shop:*` keys so the write amplification stays scoped to the hotspot use case.
- Kept hotspot recording best-effort with guarded Redis hash increments so observability failures do not affect request handling.
- Added focused unit tests covering:
  - shop hotspot increments
  - logical-expire coverage
  - non-shop prefixes being ignored
  - hotspot metric failure swallowing

## Validation

- Command: `mvn -Dtest=CacheClientTest test`
- Result: passed

## Files

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/test/java/com/hmdp/utils/CacheClientTest.java`
