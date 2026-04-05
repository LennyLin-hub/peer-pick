## Summary

Implemented lightweight Redis-backed cache observability in `CacheClient` without changing cache semantics or introducing new dependencies.

## Changes

- Added guarded metric increments to `queryWithPassThrough()` and `queryWithMutex()` for:
  - total requests
  - cache hits
  - null-placeholder hits
  - cache misses
- Stored counters in Redis hash key `metrics:cache:client` with per-prefix fields such as:
  - `cache:shop:requests`
  - `cache:shop:hits`
  - `cache:shop:nullHits`
  - `cache:shop:misses`
- Wrapped metric recording in a `try/catch` so observability failures do not change cache behavior.
- Added focused unit tests covering pass-through and mutex hit/null-hit/miss branches with mocked Redis interactions only.

## Validation

- Command: `mvn -Dtest=CacheClientTest test`
- Result: passed

## Files

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/test/java/com/hmdp/utils/CacheClientTest.java`
