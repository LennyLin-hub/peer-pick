## Recommendation

Implement the checklist item `增加点赞和关注的异常边界处理` with a narrow first slice focused on `FollowServiceImpl`.

This is the best next small, self-contained task after the already completed core-gap fixes.

## Why This Item

- It is explicitly documented in `docs/hmdp-plus-checklist.md:135-147`.
- The current follow path has clear edge-case gaps in `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java:37-62`.
- The `tb_follow` table has no unique constraint in `src/main/resources/db/hmdp.sql:72-78`, so repeated follow requests can create duplicate rows.
- Duplicate follow rows leak into downstream behavior because `BlogServiceImpl.saveBlog()` fans out to all follower rows in `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java:153-162`.
- The likely write set is small and currently clean in git, which reduces conflict risk with the already modified controller/comment/shop-type files.
- The logic is fully unit-testable with mocks and `UserHolder`; no Redis server, MQ, or DB integration is required.

## Current Code Evidence

### 1. Duplicate follow is currently possible

`FollowServiceImpl.follow()` inserts directly on every `isFollow=true` request:

- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java:42-50`

There is no pre-check for an existing relation and no schema uniqueness constraint:

- `src/main/resources/db/hmdp.sql:72-78`

### 2. Self-follow is not blocked

The method reads the current user and accepts any `followUserId`:

- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java:37-47`

There is no guard against `userId.equals(followUserId)`.

### 3. Duplicate data can affect feed fanout

Blog publish fanout iterates all follower rows:

- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java:153-162`

If duplicate follow rows exist, the same follower can be processed repeatedly.

## Proposed Scope

Keep the implementation intentionally narrow:

1. Reject invalid follow targets:
   - `followUserId == null`
   - self-follow
2. Make follow idempotent:
   - if the relation already exists, return success without inserting a duplicate row
3. Make unfollow idempotent:
   - if the relation does not exist, return success without error
4. Preserve current Redis sync behavior for real state changes only

This stays within the documented item without expanding into broader feed or like refactors.

## File Targets

- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java`
- `src/test/java/com/hmdp/service/impl/FollowServiceImplTest.java`

Optional only if the implementer wants shared constants instead of inline keys:

- `src/main/java/com/hmdp/utils/RedisConstants.java`

## Expected Test Impact

Add focused unit tests for:

- follow rejects self-follow
- follow is a no-op when the relation already exists
- unfollow is a no-op when the relation does not exist
- follow inserts and writes Redis only on a real new relation
- unfollow removes Redis membership only when a relation actually existed

These can follow the same style as:

- `src/test/java/com/hmdp/service/impl/BlogCommentsServiceImplTest.java`
- `src/test/java/com/hmdp/service/impl/ShopTypeServiceImplTest.java`

## Why Not The Other Nearby Items

### Feed pagination experience

`BlogServiceImpl.queryBlogOfFollow()` returning `Result.ok()` with `null` data on an empty inbox is also a valid small task:

- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java:167-213`

But it is less directly harmful than duplicate follow rows and does not address data integrity.

### Entry rate limiting

The rate-limiting checklist item is important, but it needs new cross-cutting infrastructure, config wiring, and policy choices across multiple endpoints. That is a larger and riskier first step.

## Final Choice

Choose `FollowServiceImpl` edge hardening as the next implementation target.

It is doc-backed, low-risk, touches clean files, and has the tightest path to deterministic unit tests.
