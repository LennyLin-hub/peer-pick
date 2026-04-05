## Summary

Added best-effort mutex contention wait observability to `CacheClient` without changing the public API or widening the implementation beyond the existing cache metrics seam.

## Changes

- Added a Redis hash metric for cumulative mutex contention wait time via `cache:shop:lockWaitMs`.
- Threaded a private retry overload through `queryWithMutex()` so failed lock attempts can carry forward the first contention timestamp until the eventual cache return or lock acquisition.
- Recorded lock wait only after actual contention, and clamped the measured duration to a non-negative millisecond value.
- Preserved best-effort observability behavior by reusing the existing guarded metric writes.
- Added focused `CacheClientTest` coverage for contention, non-contention, backward-moving time, and swallowed lock-wait metric failures.

## Validation

- Command: `mvn -Dtest=CacheClientTest test`
- Result: passed

## Files

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/test/java/com/hmdp/utils/CacheClientTest.java`
