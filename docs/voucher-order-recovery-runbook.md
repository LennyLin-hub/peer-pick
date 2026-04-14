# Voucher Order Recovery Runbook

本文档面向运维和排障人员，说明秒杀订单恢复链路里 `retry-ledger`、`replay`、`dead-letter`、`clear` 和审计查看的实际用法。

相关实现：

- 控制器：[`src/main/java/com/hmdp/controller/VoucherOrderController.java`](../src/main/java/com/hmdp/controller/VoucherOrderController.java)
- 服务实现：[`src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`](../src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java)
- 背景清单：[`docs/hmdp-plus-checklist.md`](./hmdp-plus-checklist.md)

## 1. 这套恢复链路解决什么问题

当前秒杀订单链路不是“失败就丢”，而是把异常订单保留在可恢复状态中，再由人工或定时任务处理。

服务层已经实现了三类恢复信号：

- Redis Stream 消费失败后的 `pending list` 回放。
- Redis 预占库存和用户标记的补偿与对账。
- `retry-ledger`，用于记录每个可恢复订单的恢复阶段、原因、重试时间和尝试次数。

当订单卡住时，先不要直接清理。先确认它属于哪一种状态，再决定是重放、等待对账、转死信，还是清理台账。

## 2. 可用的运维入口

`VoucherOrderController` 当前暴露了以下入口：

- `GET /voucher-order/retry-ledger/{orderId}`：查看单个订单的恢复台账。
- `GET /voucher-order/retry-ledger/summary`：查看恢复台账汇总。
- `GET /voucher-order/admin/retry-ledger/summary`：同上，给管理员面板用的别名。
- `DELETE /voucher-order/retry-ledger/{orderId}`：清理台账。
- `POST /voucher-order/retry-ledger/{orderId}/replay`：对安全的待恢复订单执行重放。
- `POST /voucher-order/retry-ledger/{orderId}/dead-letter`：把不再适合自动恢复的订单转入死信。

## 3. 先看单笔，再看批量

### 3.1 单笔查询

先查：

`GET /voucher-order/retry-ledger/{orderId}`

返回的是 `RetryLedgerEntry`，重点看这些字段：

- `orderId`：订单号。
- `userId`：用户 ID。
- `voucherId`：券 ID。
- `stage`：最近一次记录的阶段。
- `reason`：最近一次失败或恢复原因。
- `firstRetryAt`：首次进入恢复链路的时间戳。
- `lastRetryAt`：最近一次重试或更新的时间戳。
- `attempts`：累计尝试次数。
- `trackedReservationPresent`：是否还有 Redis 预占跟踪。
- `durableOrderPresent`：数据库里是否已经有持久化订单。
- `reservationPresentInRedis`：Redis 里是否还保留预占标记。

### 3.2 汇总查询

再查：

`GET /voucher-order/retry-ledger/summary`

它会返回整体恢复面：

- `trackedOrderCount`：被跟踪的订单总数。
- `readableEntryCount`：能读到完整详情的数量。
- `missingDetailEntryCount`：只有索引、但详情缺失的数量。
- `deadLetterEntryCount`：死信数量。
- `recoveryPendingEntryCount`：仍在恢复中的数量。
- `durableOrderEntryCount`：已经落库成功的数量。
- `clearableEntryCount`：当前可安全清理的数量。
- `stageCounts`：按 `stage` 聚合的分布。
- `recoveryStateCounts`：按恢复状态聚合的分布。

管理员面板如果只需要汇总，可以直接读：

`GET /voucher-order/admin/retry-ledger/summary`

## 4. 如何解释台账状态

`VoucherOrderServiceImpl` 里的判定逻辑很明确：

- `recovery-pending`：同时满足三个条件。
  - 有 Redis 预占跟踪。
  - Redis 里还有预占标记。
  - 数据库里还没有持久化订单。
- `dead-letter`：`stage = dead-letter`。
- `durable-order-present`：数据库里已经能查到订单。
- `clearable`：既不是待恢复，也不是死信，通常可以清理。

这里最重要的是 `recovery-pending`。

只要它还在 pending，就不要执行清理。因为服务层会主动拦住：

- `DELETE /voucher-order/retry-ledger/{orderId}` 会返回失败，提示仍存在待恢复预占记录。
- `POST /voucher-order/retry-ledger/{orderId}/dead-letter` 也会被拒绝，要求先重放或完成补偿。

## 5. 决策树

### 5.1 先判断有没有台账

1. `GET /voucher-order/retry-ledger/{orderId}`
2. 如果返回“重试台账不存在”：
   - 再确认订单号是否正确。
   - 如果这是一个已经处理完的历史订单，通常无需再做任何事。
   - 如果你只是在查一条已恢复完成的订单，说明它已经被清理。

### 5.2 如果台账存在，再判断是否已落库

1. 看 `durableOrderPresent`。
2. 如果为 `true`：
   - 订单已经恢复成功。
   - 直接执行 `DELETE /voucher-order/retry-ledger/{orderId}` 清理台账。
   - 如果删除时台账已经被别的流程清掉，也可以接受，接口会按幂等思路返回成功或空操作。

### 5.3 如果还没落库，再判断是否 pending

1. 看 `recoveryPending`.
2. 如果为 `true`：
   - 优先执行 `POST /voucher-order/retry-ledger/{orderId}/replay`。
   - 不要直接 `clear`。
   - 不要直接转 `dead-letter`。

### 5.4 如果不是 pending，但也不是已落库

1. 看 `stage` 和 `reason`。
2. 如果这条记录已经明显不适合继续恢复：
   - 先转死信：`POST /voucher-order/retry-ledger/{orderId}/dead-letter`
   - 再根据需要清理台账：`DELETE /voucher-order/retry-ledger/{orderId}`

这类情况通常是人工确认过，后续不再依赖自动恢复。

## 6. 各接口怎么用

### 6.1 `GET /voucher-order/retry-ledger/{orderId}`

用途：

- 单笔排障。
- 甄别订单现在卡在 stream、reconcile 还是人工修复链路。

推荐使用时机：

- 收到“订单创建失败但用户侧看起来还没完成”的反馈。
- 看见定时任务或消费日志一直重复同一个订单号。
- 需要确认是否已经落库、是否还保留 Redis 预占。

### 6.2 `GET /voucher-order/retry-ledger/summary`

用途：

- 批量巡检恢复面。
- 看有没有积压。
- 判断是否需要处理死信或长期 pending。

推荐使用时机：

- 每日巡检。
- 大促后排查。
- 对账任务报警后确认恢复面规模。

### 6.3 `DELETE /voucher-order/retry-ledger/{orderId}`

用途：

- 清理已经恢复完成的台账。
- 清理不再需要追踪的历史记录。

允许执行的前提：

- `recoveryPending = false`。

不该执行的情况：

- 订单还在 pending。
- 你还没有确认数据库是否已经落库。

如果误删风险高，先查单笔，再看汇总，再清理。

### 6.4 `POST /voucher-order/retry-ledger/{orderId}/replay`

用途：

- 对安全的待恢复订单触发一次人工重放。
- 让服务层重新走补偿 / 对账逻辑。

内部行为：

- 如果数据库已经有订单，会直接清理台账。
- 如果是死信，接口会直接返回成功，不会重复把它拉回自动恢复链路。
- 如果仍然 pending，会调用 `reconcileTrackedReservation(orderId)`。

适合场景：

- stream 消费卡住，但 Redis 预占还在。
- 对账任务遗漏了一次。
- 需要人工推动一次恢复闭环。

### 6.5 `POST /voucher-order/retry-ledger/{orderId}/dead-letter`

用途：

- 把不再适合自动恢复的订单转入死信。

适合场景：

- 人工确认后，后续不打算继续自动恢复。
- 问题已经被别的工单或补偿流程接管。
- 需要保留审计痕迹，但不再让它继续占用恢复队列。

注意：

- 仍然 pending 时不能直接转死信。
- 已经恢复完成的订单不应转死信，应该直接清理台账。

## 7. `replay`、`clear`、`dead-letter` 的顺序

标准顺序是：

1. 查单笔。
2. 判断是否 pending。
3. 如果 pending，先 `replay`。
4. 如果恢复成功，`clear`。
5. 如果确认不会再自动恢复，`dead-letter`。
6. 死信只做终态记录，不要反复重放。

不要跳步直接清理。`clear` 适用于“已经恢复完成”或“明确不需要再恢复”的记录，不适用于仍然持有 Redis 预占的订单。

## 8. 如果重放后还是 pending

如果 `POST /voucher-order/retry-ledger/{orderId}/replay` 之后，单笔查询仍显示 `recoveryPending = true`，按这个顺序处理：

1. 再查一次单笔，确认 `trackedReservationPresent` 和 `reservationPresentInRedis` 是否还在。
2. 看 `reason` 和 `stage`，判断是 stream 消费阻塞、对账补偿失败，还是人工死循环。
3. 等待后台定时任务：
   - `handlePendingList()` 每 30 秒执行一次。
   - `reconcileStaleReservations()` 每 60 秒执行一次。
4. 如果仍然没有变化，说明问题不在“重放次数不够”，而在底层恢复条件没有满足。
5. 这时不要反复清理台账，先确认 Redis 预占和数据库订单的真实状态。

### 8.1 常见原因

- Redis 预占还在，但数据库订单一直没有成功落库。
- 订单锁竞争导致重复消费被暂缓。
- 补偿脚本执行失败，导致恢复链路继续保留 pending。
- 台账详情被清掉了，但索引还在，导致摘要里出现 `missingDetailEntryCount`。

### 8.2 该怎么做

- 如果 `durableOrderPresent = true`：
  - 直接清理台账。
- 如果 `durableOrderPresent = false` 且 Redis 预占仍在：
  - 继续重放，或者等对账任务完成。
- 如果 `durableOrderPresent = false` 且 Redis 预占也不在：
  - 这条记录通常已经没有可恢复对象，确认后可清理。
- 如果业务已确认不再自动恢复：
  - 先转死信，再按需清理。

## 9. 和后台恢复任务的关系

这部分逻辑不是孤立的，服务本身还有两个后台恢复面：

- Stream 消费主循环：
  - `pollNewOrderRecordsOnce()` 消费新消息。
  - `handlePendingList()` 回放 pending list。
- 预约对账：
  - `reconcileStaleReservations()` 扫描 stale 的预占跟踪。

所以，人工操作不是替代后台任务，而是给后台任务一个明确的恢复方向。

你可以把它理解成：

- `replay`：推动一次恢复。
- `clear`：收尾。
- `dead-letter`：终止自动恢复。
- `summary`：看整体积压。
- `query`：看单笔细节。

## 10. 快速排障模板

### 场景 A：订单一直卡在恢复中

1. `GET /voucher-order/retry-ledger/{orderId}`
2. 如果 `recoveryPending = true`，执行：
   - `POST /voucher-order/retry-ledger/{orderId}/replay`
3. 再查一次。
4. 如果已恢复，执行：
   - `DELETE /voucher-order/retry-ledger/{orderId}`

### 场景 B：订单已经落库，但台账还在

1. `GET /voucher-order/retry-ledger/{orderId}`
2. 确认 `durableOrderPresent = true`
3. 执行：
   - `DELETE /voucher-order/retry-ledger/{orderId}`

### 场景 C：订单不再需要自动恢复

1. `GET /voucher-order/retry-ledger/{orderId}`
2. 确认它不是 pending。
3. 执行：
   - `POST /voucher-order/retry-ledger/{orderId}/dead-letter`
4. 视需要再执行：
   - `DELETE /voucher-order/retry-ledger/{orderId}`

### 场景 D：汇总里 pending 一直不降

1. `GET /voucher-order/retry-ledger/summary`
2. 关注：
   - `recoveryPendingEntryCount`
   - `deadLetterEntryCount`
   - `missingDetailEntryCount`
3. 对 pending 数最高的订单逐个查单笔。
4. 先恢复，再清理，不要反向操作。

## 11. 什么时候需要升级处理

如果出现下面任一情况，说明已经不是普通运维恢复问题：

- `recoveryPendingEntryCount` 长时间不降。
- 同一订单连续重放后仍然 pending。
- `missingDetailEntryCount` 持续增长。
- 死信数量快速上升。
- 汇总里出现大量 `durableOrderPresent`，但台账没有被清理。

这时应该：

1. 把问题订单号和 `reason` 记录下来。
2. 对照 `VoucherOrderServiceImpl` 的恢复路径核对 Redis 和数据库状态。
3. 再决定是继续重放、清理，还是作为独立故障升级处理。

## 12. 最后原则

- 先查，再动手。
- pending 期间不清理。
- 已落库就清理。
- 不再恢复就转死信。
- 汇总用于巡检，单笔用于决策。

