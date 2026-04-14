# TEST-001

## Scope

- Validate only the first sharding-preparation increment.
- Keep coverage focused on currently exposed seams:
  - `userId`-scoped order guard behavior in `VoucherOrderServiceImpl.createVoucherOrder()`
  - visible `seckillVoucher()` success semantics
  - `RedisIdWorker` order ID allocation boundary

## Added Tests

- `VoucherOrderServiceImplTest.createVoucherOrderUsesUserVoucherGuardBeforePersistence()`
  - proves duplicate-order protection still keys off `userId + voucherId`
  - proves the duplicate path exits before stock deduction and persistence
- `VoucherOrderServiceImplTest.seckillVoucherReturnsGeneratedOrderIdOnSuccess()`
  - proves the seckill success path still returns the generated order ID unchanged
- `RedisIdWorkerTest.nextIdUsesOrderPrefixCounterAndPreservesSequenceBits()`
  - proves order IDs still use the `order` Redis counter namespace
  - proves the low 32 bits preserve the Redis sequence value

## Verification

- Affected tests:
  - `mvn -Dmaven.repo.local=/tmp/m2-repo -q -Dtest=VoucherOrderServiceImplTest,RedisIdWorkerTest test`
- Full suite:
  - `mvn -Dmaven.repo.local=/tmp/m2-repo -q test`

Both commands exited with code `0`.
