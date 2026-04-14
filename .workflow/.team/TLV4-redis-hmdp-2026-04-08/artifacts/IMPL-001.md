# IMPL-001 Sharding Prep Core Implementation

## Scope

- 固化 `userId` 作为 voucher order 的首个分片键。
- 增加分片感知的订单 ID 分配包装，但不把分片位编码进 ID。
- 把 voucher order 的持久化读写收敛到路由仓储边界。
- 在单库内补齐 `tb_voucher_order_{00,01}` 与 `tb_voucher_order_reconcile_{00,01}` DDL。

## What Changed

- 新增 `VoucherOrderShardingProperties`，通过 `hmdp.sharding.voucher-order.shard-count` 管理首个增量的物理分表数量。
- 新增 `VoucherOrderShardRouter` / `UserIdVoucherOrderShardRouter`，把 `userId -> shard` 的契约显式化。
- 新增 `VoucherOrderRoutingContext` 和 MyBatis-Plus `DynamicTableNameInnerInterceptor`，让逻辑表名在仓储层按路由切换到物理表。
- 新增 `VoucherOrderIdGenerator`，在生成订单 ID 时同时返回路由结果。
- 新增 `VoucherOrderRepository` / `MybatisVoucherOrderRepository`，将 `count` / `insert` / `findById` 迁移到路由边界内执行。
- `VoucherOrderServiceImpl` 改为通过新 ID 分配器和仓储边界工作，现有补偿、重试、对账流程保持不变。

## Verification

- `mvn -Dmaven.repo.local=/tmp/m2repo -Dtest=UserIdVoucherOrderShardRouterTest,MybatisVoucherOrderRepositoryTest -DfailIfNoTests=false test`
- `mvn -Dmaven.repo.local=/tmp/m2repo -Dtest=VoucherOrderServiceImplTest -DfailIfNoTests=false test`
