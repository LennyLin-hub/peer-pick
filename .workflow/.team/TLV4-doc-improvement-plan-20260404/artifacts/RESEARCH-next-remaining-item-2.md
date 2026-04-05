## Recommendation

Implement the remaining documented `增加点赞和关注的异常边界处理` slice in `BlogServiceImpl.likeBlog()`.

The follow half of that checklist item is already addressed in [src/main/java/com/hmdp/service/impl/FollowServiceImpl.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/service/impl/FollowServiceImpl.java#L39), so the next smallest doc-backed task is the like-path hardening in [src/main/java/com/hmdp/service/impl/BlogServiceImpl.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/service/impl/BlogServiceImpl.java#L96).

## Why This Item

- The checklist still has `增加点赞和关注的异常边界处理` open at [docs/hmdp-plus-checklist.md](/home/chuan/project/backend/redis-hmdp/docs/hmdp-plus-checklist.md#L140).
- The current `likeBlog()` implementation dereferences `UserHolder.getUser()` with no null guard at [src/main/java/com/hmdp/service/impl/BlogServiceImpl.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/service/impl/BlogServiceImpl.java#L98).
- The same method returns `Result.ok()` even if the target blog does not exist, because the DB update result is ignored and there is no pre-check for `getById(id)` at [src/main/java/com/hmdp/service/impl/BlogServiceImpl.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/service/impl/BlogServiceImpl.java#L101).
- The existing test class only covers `queryBlogOfFollow()` at [src/test/java/com/hmdp/service/impl/BlogServiceImplTest.java](/home/chuan/project/backend/redis-hmdp/src/test/java/com/hmdp/service/impl/BlogServiceImplTest.java#L30), so adding like-edge tests is a small, isolated extension.
- README still documents the intended like-toggle semantics, including one-like-per-user behavior, at [README.md](/home/chuan/project/backend/redis-hmdp/README.md#L4697) and [README.md](/home/chuan/project/backend/redis-hmdp/README.md#L4833).

## Proposed Scope

Keep the change intentionally narrow:

1. Reject unauthenticated like/unlike requests instead of throwing `NullPointerException`.
2. Reject missing or nonexistent blog IDs before mutating Redis or the `liked` counter.
3. Preserve current toggle behavior for real records only.
4. Add focused unit tests around the failure and success boundaries.

## File Targets

- [src/main/java/com/hmdp/service/impl/BlogServiceImpl.java](/home/chuan/project/backend/redis-hmdp/src/main/java/com/hmdp/service/impl/BlogServiceImpl.java)
- [src/test/java/com/hmdp/service/impl/BlogServiceImplTest.java](/home/chuan/project/backend/redis-hmdp/src/test/java/com/hmdp/service/impl/BlogServiceImplTest.java)

## Expected Tests

- unauthenticated `likeBlog()` returns a failure result
- missing/nonexistent blog returns a failure result and does not touch Redis
- first like increments state and writes to the ZSET
- repeated like toggles to unlike and removes the member

## Why Not The Other Remaining Items

### Cache rebuild-count / lock-wait observability

Those checklist items are valid, but they are less narrow than the already completed hit/null-hit metrics slice and require timing or async-path instrumentation inside `CacheClient`.

### Blog publish / comments completion

Those are doc-backed too, but they expand into larger multi-method or multi-controller work and no longer fit the smallest self-contained target.

### Rate limiting / seckill reliability

Those items cross infrastructure boundaries and are not low-risk single-file changes.

## Collision Note

`BlogServiceImpl.java` is already modified in the current worktree. Under the repo's multi-CLI safety rule, the next executor should stack the change on top of the existing WIP in that file instead of overwriting or rebasing it blindly.

## Final Choice

Choose `BlogServiceImpl.likeBlog()` edge hardening next.

It is the smallest remaining documented item, stays unit-testable with mocks, avoids external services, and keeps the write set to one service plus one test file.
