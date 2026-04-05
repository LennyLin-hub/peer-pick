## Summary

Added best-effort cache rebuild observability to `CacheClient` for the documented rebuild flows without changing cache semantics.

## Changes

- Added Redis hash metrics for:
  - rebuild count via `cache:shop:rebuilds`
  - cumulative rebuild duration in milliseconds via `cache:shop:rebuildDurationMs`
- Recorded rebuild metrics around the actual rebuild execution in:
  - `queryWithMutex()` after a successful lock acquisition
  - `queryWithLogicalExpire()` background rebuild work
- Introduced a package-private executor/time seam so `CacheClientTest` can deterministically validate async rebuild metrics without widening the production API surface.
- Kept observability best-effort by reusing the existing guarded Redis metric writes.

## Validation

- Command: `mvn -Dtest=CacheClientTest test`
- Result: passed

## Files

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/test/java/com/hmdp/utils/CacheClientTest.java`
