## Summary

Implemented the documented `优化 feed 流分页体验` slice in `BlogServiceImpl`.

- Normalized `queryBlogOfFollow()` so empty inboxes and exhausted cursors return `Result.ok(ScrollResult)` instead of `Result.ok()` with `null` data.
- Preserved the existing endpoint and DTO shape by continuing to return `ScrollResult` with `list`, `minTime`, and `offset`.
- Restored the cursor carryover logic for mixed-score pages so pagination remains stable across repeated timestamps.
- Added focused unit tests that exercise empty-feed, exhausted-page, and offset-normalization behavior without Redis or MyBatis integration.

## Files Modified

- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/BlogServiceImplTest.java`

## Validation

- `mvn -q -Dtest=BlogServiceImplTest test` ✅
- `mvn -q -DskipTests compile` ✅

## Convergence Notes

- The write set stayed inside `BlogServiceImpl`, a new directly related service test, and session artifact files.
- Existing API shape was preserved: `BlogController.queryBlogOfFollow()` and `ScrollResult` remain unchanged.
- Empty or exhausted feed pages now return a consistent empty `ScrollResult` that preserves the caller cursor.
- No local session `tasks.json` was present, so there was no task-state file to update.
