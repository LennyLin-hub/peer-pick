# Docs and Memory Discovery

## Session Scan

- Active team session found at `.workflow/.team/TLV4-doc-improvement-plan-20260404/`.
- No separate `TLV4-redis-hmdp-2026-04-04` session exists.
- Only recent workflow session in the repo is the current doc-improvement-plan session, so there is no second active workflow to reconcile.
- Important doc drift: an older workflow artifact recommended fixing Redis Stream name alignment, but that is already done in the current code via `ORDER_STREAM_KEY = "stream.orders"` and shared ack usage in `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:42-45` and `:174-176`.

## Completed Baseline

`project_memory.md` and the dirty worktree show these checklist-backed items are already completed and should be treated as done for follow-on planning:

- core controller/service gaps in `BlogController`, `VoucherOrderController`, `BlogCommentsController`, `ShopTypeServiceImpl`
- follow/blog edge hardening in `FollowServiceImpl` and `BlogServiceImpl`
- cache metrics and shop query/preheat metrics in `CacheClient` and `ShopServiceImpl`
- login/code anti-brush protection in `MvcConfig` and `LoginRateLimitInterceptor`
- voucher-order stream read/ack stream-key alignment in `VoucherOrderServiceImpl`

## Actionable Remaining Tasks

### 1. Seckill reliability and recovery

This is the highest-value unfinished block and matches the next step called out in `project_memory.md`.

- Open doc items:
  - order state machine
  - compensation after order-creation failure
  - dedupe/idempotency key design
  - reconciliation task
  - failed/pending message recovery beyond the already-fixed stream-key issue
  - stock/order consistency checks
- Why it is still open:
  - Redis decrements stock and adds the user marker before durable order creation in `src/main/resources/seckill.lua:19-23`.
  - Order persistence still happens later in `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:198-240`.
  - There is no durable order status, retry record, reconciliation log, or compensation entrypoint in the current code.
- Likely files to change:
  - `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
  - `src/main/java/com/hmdp/controller/VoucherOrderController.java`
  - `src/main/resources/seckill.lua`
  - new order-state / reconciliation / retry task classes under `src/main/java/com/hmdp/service` and `src/main/java/com/hmdp/utils` or `task`
  - tests under `src/test/java/com/hmdp/service/impl/`
- Dependencies:
  - schema changes for order state / reconciliation data
  - retry or scheduled-task mechanism
  - idempotency key strategy and duplicate detection persistence
- Risks:
  - `VoucherOrderServiceImpl.java` is already dirty, so new work must layer on top of existing WIP
  - stream/Lua/DB consistency changes can easily create double-compensation or unrecoverable stock drift if the state model is vague

### 2. Rate limiting expansion

- Open doc items:
  - unified limiter
  - per-IP, per-user, per-endpoint rules
  - stricter seckill throttling
  - explicit reject reason and logs
  - dynamic thresholds / whitelist if following the upgrade-plan target
- Current gap:
  - only `/user/code` and `/user/login` are wired in `src/main/java/com/hmdp/config/MvcConfig.java:32-37`
  - the limiter keys by remote IP + URI + minute only in `src/main/java/com/hmdp/utils/LoginRateLimitInterceptor.java:65-70`
  - there is no user dimension, seckill-specific rule, whitelist, or structured denial logging
- Likely files to change:
  - `src/main/java/com/hmdp/config/MvcConfig.java`
  - `src/main/java/com/hmdp/utils/LoginRateLimitInterceptor.java`
  - `src/main/java/com/hmdp/controller/UserController.java`
  - `src/main/java/com/hmdp/controller/VoucherOrderController.java`
  - likely a new reusable rate-limit rule/component
- Dependencies:
  - decide whether user identity is resolved before or inside rate limiting
  - define rule source and threshold configuration
- Risks:
  - `MvcConfig.java` is already dirty
  - current interceptor ordering gives both rate-limit and refresh-token interceptors `order(0)`, so expanding user-based throttling without clarifying ordering is brittle

### 3. Cache hardening beyond metrics

- Open doc items:
  - local L1 cache
  - Bloom filter for invalid IDs
  - hotspot-key tracking
  - preheat-effect tracking if desired beyond the current preheat counters
- Current gap:
  - `CacheClient` has metrics and rebuild logic, but no L1 cache or Bloom filter in `src/main/java/com/hmdp/utils/CacheClient.java`
  - `ShopServiceImpl` uses logical-expire reads and preheat helpers, but not layered local cache or Bloom interception in `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java:53-87`
- Likely files to change:
  - `src/main/java/com/hmdp/utils/CacheClient.java`
  - `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
  - `src/main/java/com/hmdp/utils/RedisConstants.java`
  - tests under `src/test/java/com/hmdp/utils/` and `src/test/java/com/hmdp/service/impl/`
- Dependencies:
  - invalidation strategy between L1 and Redis
  - Bloom filter population and false-positive tolerance
- Risks:
  - both main files are already dirty
  - this is a behavior change, not just observability, so regression risk is higher than the recent metric-only patches

### 4. Technology stack upgrade

- Still fully open in the checklist.
- Current repo state is still Spring Boot `2.7.5` and Java `1.8` in `pom.xml:5-18`.
- There are many `javax.*` imports still present across the codebase, including servlet and annotation usage.
- Likely files to change:
  - `pom.xml`
  - `src/main/java/com/hmdp/HmDianPingApplication.java`
  - `src/main/java/com/hmdp/config/MvcConfig.java`
  - most controllers/interceptors/services using `javax.*`
- Dependencies:
  - Boot 3 / Java 17 upgrade branch
  - compatibility pass for MyBatis Plus, Redis, Redisson, and test setup
- Risks:
  - this is a repo-wide migration and does not fit well as a small continuation on top of the current dirty tree

### 5. Longer-tail backlog

Still untouched and not good candidates for the next small patch:

- sharding preparation
- failure-recovery console/manual repair entrypoints
- operations/marketing features
- broader social/blog completion beyond the already-fixed controller/comment items

## Recommended Next Step

If the goal is to continue the current doc-driven hardening thread, start with the seckill reliability/recovery block, not the tech-stack migration.

The narrowest useful slice inside that block is:

1. introduce a durable order-processing state or reconciliation marker
2. add a retry/compensation scan entrypoint
3. cover failure cases where Redis accepted the order but DB persistence did not complete

That stays aligned with both `project_memory.md` and the upgrade docs, and it addresses the highest-risk unfinished path in the current codebase.
