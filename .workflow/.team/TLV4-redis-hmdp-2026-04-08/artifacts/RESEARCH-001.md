# RESEARCH-001 Sharding Discovery

## Verdict

The current voucher-order path is ready for a sharding-prep seam, not for a full distributed rollout. The smallest correct first increment is:

1. Fix `userId` as the voucher-order shard key.
2. Add an order-facing router and ID-allocation seam.
3. Route voucher-order persistence behind that seam.
4. Add shard-suffixed order and reconcile DDL in the existing single database.
5. Extend focused regression tests around routing and compensation.

## Current Order And Seckill Flow

- `VoucherOrderController.seckillVoucher()` is a thin entrypoint into `IVoucherOrderService.seckillVoucher()` and does not own any persistence logic.
  - Evidence: `src/main/java/com/hmdp/controller/VoucherOrderController.java:29`
  - Evidence: `src/main/java/com/hmdp/service/IVoucherOrderService.java:15`
- `VoucherOrderServiceImpl.seckillVoucher()` allocates `orderId` through `RedisIdWorker`, then executes `seckill.lua`, which decrements Redis stock, records the buyer set, stores reservation tracking, and pushes a Redis Stream message.
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:747`
  - Evidence: `src/main/java/com/hmdp/utils/RedisIdWorker.java:27`
  - Evidence: `src/main/resources/seckill.lua:23`
- A single-thread worker reads `stream.orders`, acquires `lock:order:{userId}`, and calls `createVoucherOrder()` through the proxied service.
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:90`
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:196`
- `createVoucherOrder()` still assumes one logical order table: duplicate checks use `query().eq("user_id", userId).eq("voucher_id", voucherId).count()`, durable checks use `getById(orderId)`, and persistence is `save(voucherOrder)`.
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:296`
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:312`
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:700`
- Stock deduction is still a single-row update on `tb_seckill_voucher`, and voucher creation still writes one `tb_seckill_voucher` row per voucher.
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:300`
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherServiceImpl.java:43`

## Persistence Boundaries

### Voucher order

- `VoucherOrder` is hard-mapped to `tb_voucher_order`.
  - Evidence: `src/main/java/com/hmdp/entity/VoucherOrder.java:21`
- `VoucherOrderMapper` is an empty `BaseMapper`, so service code depends on MyBatis-Plus default table resolution.
  - Evidence: `src/main/java/com/hmdp/mapper/VoucherOrderMapper.java:12`
- The DDL defines one physical order table with a unique key on `(user_id, voucher_id)`.
  - Evidence: `src/main/resources/db/hmdp.sql:244`

### Seckill stock

- `SeckillVoucher` is hard-mapped to `tb_seckill_voucher`, keyed by `voucher_id`.
  - Evidence: `src/main/java/com/hmdp/entity/SeckillVoucher.java:21`
  - Evidence: `src/main/resources/db/hmdp.sql:85`
- For the first increment, this table can stay unsharded because the order write path is the bottleneck called out by plan and docs.

### Recovery / ledger

- Reservation tracking and retry-ledger state live in Redis under `orderId`.
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:53`
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:58`
- `queryRetryLedgerSummary()` iterates the full Redis ledger set, which is acceptable now but should not be mirrored into a sharded DB table without a shard-local plan.
  - Evidence: `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java:369`

## ID Generation And Routing

- `RedisIdWorker` builds IDs from a UTC timestamp plus a daily Redis sequence under `icr:{prefix}:{date}`.
  - Evidence: `src/main/java/com/hmdp/utils/RedisIdWorker.java:15`
  - Evidence: `src/main/java/com/hmdp/utils/RedisIdWorker.java:37`
- This is globally unique enough for the current system, but it does not encode or even accept shard context.
- The best first step is not to encode shard bits into the ID yet. Add an order-facing seam that can receive `userId` and cooperate with a router while preserving the existing Redis uniqueness behavior.

## Existing Routing Abstractions

- There is no datasource router, no sharding middleware, and no repository abstraction that can swap physical tables.
  - Evidence: `src/main/resources/application.yaml:6`
  - Evidence: `src/main/java/com/hmdp/config/MybatisConfig.java:10`
- `application.yaml` defines one datasource only, and `MybatisConfig` only adds pagination.
- That means the first increment should stay inside one datasource and prove the routing contract through shard-suffixed tables, not through infrastructure rollout.

## Minimum Correct File Set

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
  - Replace direct `query()/save()/getById()` assumptions with a routed persistence seam.
- `src/main/java/com/hmdp/service/IVoucherOrderService.java`
  - Expose or align any order-facing seam changes needed by callers/tests.
- `src/main/java/com/hmdp/utils/RedisIdWorker.java`
  - Add an order-facing wrapper or API extension for shard-aware allocation context.
- `src/main/java/com/hmdp/entity/VoucherOrder.java`
  - Stop hard-wiring one table name if routing will choose physical tables dynamically.
- `src/main/java/com/hmdp/config/MybatisConfig.java`
  - Add routing-related MyBatis configuration only if the chosen seam needs it.
- `src/main/resources/application.yaml`
  - Add shard-count / router config while keeping one datasource.
- `src/main/resources/db/hmdp.sql`
  - Add `tb_voucher_order_{00..NN}` and first-pass reconcile table DDL.
- `src/test/java/com/hmdp/service/impl/VoucherOrderServiceImplTest.java`
  - Extend coverage for routed duplicate checks, routed persistence, and compensation parity.

## Key Risks

- The database unique key `(user_id, voucher_id)` is the last durable duplicate-order guard. Routing must preserve this invariant within a deterministic target shard.
- `hasDurableVoucherOrder()` combines `getById(orderId)` with a `userId + voucherId` count. Any half-routed state here can break reconciliation correctness.
- Retry-ledger summary is global by design today; a future persistent ledger must not force mandatory full-shard fan-out for normal reads.
- Putting shard bits into IDs too early would freeze the first shard-count decision into external semantics.

## Recommendation

Proceed with the planned first increment from `PLAN-001`: userId-based router contract, shard-aware order ID seam, routed voucher-order persistence, shard-suffixed DDL in the current database, and focused regression coverage. Do not shard `tb_seckill_voucher`, add operational features, or introduce multi-datasource infrastructure in the same slice.
