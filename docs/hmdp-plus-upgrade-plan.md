# 黑马点评升级版改进方案

本文档把 `redis-hmdp` 当前仓库映射到 JavaUp 的 Plus 版思路，目标是把现有的 Redis 实战项目升级成更接近生产环境的版本。

## 现有基础

当前仓库已经具备以下基础能力，适合作为升级起点：

- Redis 共享登录态与 token 刷新
- 商铺缓存、空值缓存、互斥锁、逻辑过期封装
- 秒杀 Lua 原子校验
- Redis Stream 异步订单处理
- Redisson 分布式锁
- GEO 附近商户
- Bitmap 签到
- Set 关注与共同关注
- ZSet 点赞、点赞榜单、Feed 流

对应实现主要集中在：

- `src/main/java/com/hmdp/service/impl/UserServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java`
- `src/main/java/com/hmdp/utils/CacheClient.java`

## 升级目标

Plus 版的核心不是补业务，而是补生产级能力：

1. 入口流量控制前置，避免热点接口直接打爆后端。
2. 缓存体系升级为多层防护，降低穿透和击穿风险。
3. 秒杀链路具备可靠投递、幂等、对账和补偿能力。
4. 消息链路具备更强的可靠性和可恢复性。
5. 订单和热点写入链路具备扩展能力，支持分库分表。
6. 整个系统具备可观测、可压测、可回滚的闭环。

## 推荐实施顺序

### 第一阶段

- 升级基础技术栈
- 建立入口限流
- 强化缓存体系

### 第二阶段

- 重构秒杀链路
- 引入可靠消息和补偿机制
- 增加一致性对账

### 第三阶段

- 分库分表
- 可观测性
- 运营增强功能

## 目标能力拆解

### 1. 入口限流

当前仓库没有完整的限流能力，Plus 版需要把“资格控制”和“速率控制”前移到入口。

建议实现：

- 按接口限流
- 按用户限流
- 按 IP 限流
- 秒杀接口单独限流
- 支持动态阈值和白名单

建议落点：

- 新增限流组件
- 在拦截器或网关层接入
- 优先保护 `user/login`、`user/code`、`voucher-order/seckill/*`

### 2. 多层缓存

当前 `CacheClient` 已经支持空值缓存、互斥锁和逻辑过期，但还没有布隆过滤器和本地缓存。

建议实现：

- 本地缓存作为 L1
- Redis 作为 L2
- 布隆过滤器拦截非法 key
- 热点数据预热
- 缓存命中率和重建耗时统计

建议落点：

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`

### 3. 秒杀链路可靠性

当前实现已经有 Lua 和 Redis Stream，但 Plus 版要补齐“扣减成功后如何保证订单一定可恢复”的问题。

建议实现：

- 订单创建前后状态机
- 本地消息表或 Outbox
- 消费幂等
- 失败重试
- 补偿任务
- 订单对账日志

建议落点：

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- 新增订单状态/对账相关表

### 4. 消息可靠性

JavaUp 的 Plus 版文档明确把 Redis Stream 的简单异步消费，升级为更完整的消息可靠性体系。

建议实现：

- 生产确认
- 失败重试
- 死信队列
- 延迟消息
- 消费幂等

如果继续沿用 Redis Stream，也要补：

- pending list 恢复
- 消费失败补偿
- 消息去重

如果按照 Plus 版方向升级，则建议迁移到 Kafka。

### 5. 分库分表

当前仓库还是单库单表，Plus 版方案会把订单、对账日志、券相关热点表拆分。

建议实现：

- 全局 ID 生成器
- 订单表路由
- 分片内对账
- 差异补偿

建议落点：

- 订单表、秒杀券表、对账表
- ID 生成工具

### 6. 故障闭环

Plus 版强调的是“失败后知道怎么恢复”，而不是单次成功。

建议实现：

- Redis 扣减成功但订单失败的回滚或补偿
- Redis 和数据库数据对账
- 消息失败后自动重试
- 关键异常可人工介入

### 7. 运营增强

这是加分项，不影响主链路，但能增强项目完整度。

建议实现：

- 店铺每日 Top 买家
- 订阅到券提醒
- 开抢前预通知
- 活动热度统计

## 当前仓库适配建议

建议先保留现有业务结构，不要推倒重写。优先改造这些模块：

1. `CacheClient`
2. `ShopServiceImpl`
3. `VoucherOrderServiceImpl`
4. `MvcConfig`
5. `UserServiceImpl`

这样可以最大限度复用已有代码，同时把 Plus 版最有价值的能力补进来。

## 结论

这个项目的升级路线可以概括为：

- 从“能用的 Redis 实战项目”
- 升级为“具备限流、缓存防护、消息可靠性、对账补偿、可观测能力的工程化项目”

这比单纯再加几个业务接口更有简历价值。
