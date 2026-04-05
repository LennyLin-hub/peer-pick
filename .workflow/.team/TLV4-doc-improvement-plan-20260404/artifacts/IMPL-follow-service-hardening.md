## Summary

Implemented the documented `增加点赞和关注的异常边界处理` slice in `FollowServiceImpl`.

- Rejected invalid follow requests for unauthenticated users, null follow targets, self-follow, and null follow-operation flags.
- Made follow idempotent by checking the current relation before inserting a new `tb_follow` row.
- Made unfollow idempotent by checking the current relation before deleting.
- Kept Redis follow-set updates tied to successful database state changes only.
- Added focused unit tests around the new behavior without introducing Redis or MyBatis integration dependencies.

## Files Modified

- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/FollowServiceImplTest.java`

## Validation

- `mvn -q -Dtest=FollowServiceImplTest test` ✅
- `mvn -q -DskipTests compile` ✅

## Convergence Notes

- The write set stayed inside the follow service and relevant tests.
- Existing API shape was preserved: `follow(Long, Boolean)` still returns `Result`.
- This change hardens repeat requests at the application layer, but it does not replace a database uniqueness constraint for concurrent duplicate follow races.
- No local session `tasks.json` was present, so there was no task-state file to update.
