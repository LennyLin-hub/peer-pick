## Summary

Implemented the documented `增加点赞和关注的异常边界处理` like-path slice in `BlogServiceImpl`.

- Rejected unauthenticated like requests with a failure `Result` instead of allowing a `NullPointerException`.
- Rejected null and nonexistent blog ids before reading or mutating Redis like state.
- Preserved the existing like/unlike toggle behavior for real blog records.
- Added focused unit coverage for the new guard behavior and both toggle directions.

## Files Modified

- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/BlogServiceImplTest.java`

## Validation

- `mvn -Dtest=BlogServiceImplTest test` ✅

## Convergence Notes

- Existing API shape was preserved: `likeBlog(Long)` still returns `Result`.
- The write set stayed within the assigned service and test file, layered on top of the existing pagination WIP already present in `BlogServiceImpl.java`.
- Helper methods were extracted only to make the edge behavior unit-testable without Redis or MyBatis integration setup.
