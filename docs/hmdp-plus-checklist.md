# 黑马点评升级版细化清单

这个清单按“能直接改代码”的粒度拆分，便于逐项落地。

## P0 级任务

### 1. 技术栈升级

- [x] 将 Spring Boot 升级到 3.x
- [x] 将 Java 版本升级到 17+
- [x] 检查并替换 `javax.*` 为 `jakarta.*`
- [x] 升级 MyBatis Plus、Redis、Redisson、Jackson 等依赖
- [x] 验证启动类、配置类、过滤器、拦截器是否兼容新版本

结果：

- 已升级到 Spring Boot `3.4.4`
- 已升级到 Java `17`
- 已迁移 `javax.*` 到 `jakarta.*`
- 已升级 MyBatis Plus、Redis、Redisson 和 MySQL 依赖
- `mvn -Dmaven.repo.local=/tmp/m2repo test` 通过

相关文件：

- `pom.xml`
- `src/main/java/com/hmdp/HmDianPingApplication.java`
- `src/main/java/com/hmdp/config/MvcConfig.java`

### 2. 入口限流

- [x] 增加统一限流组件
- [x] 按 IP、用户、接口维度限流
- [x] 给秒杀接口设置更严格的阈值
- [x] 给验证码和登录接口加防刷保护
- [x] 增加拒绝原因和限流日志

结果：

- 已基于 `LoginRateLimitInterceptor` 落地统一限流入口
- 已覆盖 `/user/code`、`/user/login`、`/blog`、`/blog-comments`、`/voucher-order/seckill/**`
- 已支持按 IP、按用户、按接口组合限流
- 已支持白名单与 `hmdp.rate-limit` 阈值覆盖
- 已返回明确的 `429` JSON 原因，并记录拒绝日志

相关文件：

- 新增限流拦截器或网关组件
- `src/main/java/com/hmdp/config/MvcConfig.java`
- `src/main/java/com/hmdp/controller/UserController.java`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`

### 3. 秒杀可靠性闭环

- [x] 把秒杀订单状态设计成可追踪状态机
- [x] 补充订单创建失败后的补偿逻辑
- [x] 设计消息/事件去重键
- [x] 增加订单对账任务
- [x] 对 pending 消息和失败消息做恢复
- [x] 增加库存与订单的一致性检查

当前进展：

- 已补齐 Redis 预占库存 / 用户资格的 Lua 补偿
- 已实现 pending list 恢复、重试台账、重放 / 死信 / 清理入口
- 已增加预约跟踪与定时 reconciliation，对 Redis 预占和持久化订单做一致性修复
- 已补上初始订单状态枚举和 processed-message 去重层，当前可以跳过已解决的流记录
- 后续如果继续深化，可再补更完整的状态转移校验和消息中间件级别幂等

相关文件：

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/main/resources/seckill.lua`

### 4. 缓存体系升级

- [x] 给热点商铺加本地缓存
- [x] 引入布隆过滤器拦截非法 ID
- [x] 对商铺详情做缓存预热
- [x] 把逻辑过期与异步重建变成默认策略
- [x] 增加缓存命中率统计
- [x] 增加空值命中统计

结果：

- `ShopServiceImpl` 已提供店铺 L1 本地缓存
- 已基于 Redis bitmap 做非法店铺 ID 预检
- `saveShop2Redis()` 已支持预热逻辑过期缓存
- `queryById()` 已默认走逻辑过期读取，冷启动时回源并补写
- `CacheClient` 已统计 request / hit / null-hit / miss / rebuild / lock-wait

相关文件：

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/main/java/com/hmdp/utils/RedisConstants.java`

## P1 级任务

### 5. 消息可靠性

- [x] 如果继续使用 Redis Stream，补 pending list 恢复
- [ ] 如果迁移 Kafka，补生产确认、消费确认、重试和死信队列
- [x] 增加消息幂等判断
- [x] 增加消费失败后的补偿入口
- [ ] 增加消息处理日志

当前进展：

- 现阶段仍沿用 Redis Stream
- 已实现 pending list 恢复、重试台账、人工 replay / dead-letter
- 已补上 processed-message 标记，重复流记录会在已解决时直接跳过
- Kafka 化和更完整的消息处理日志仍未开始

相关文件：

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- 新增消息生产与消费模块

### 6. 分库分表准备

- [ ] 设计订单分片键
- [ ] 引入全局 ID 生成器
- [ ] 拆分订单表和对账表
- [ ] 预留分库分表路由层
- [ ] 增加分片内一致性校验任务

相关文件：

- 新增 ID 工具类
- 新增路由配置
- 新增订单相关表结构

### 7. 故障恢复与对账

- [x] 增加 Redis 与数据库对账流程
- [x] 增加失败订单回滚或重试
- [x] 增加补偿任务定时扫描
- [x] 增加异常订单人工修复入口

结果：

- 已实现预约跟踪 + 定时 reconciliation
- 已在持久化失败时回滚 Redis 预占并保留可重试语义
- 已暴露 retry-ledger 查询、汇总、重放、死信、清理入口
- 运营入口已增加白名单权限拦截

相关文件：

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- 新增对账 service / task

### 8. 缓存和热点观测

- [x] 统计热点 key
- [x] 统计缓存重建次数和耗时
- [x] 统计锁等待时间
- [x] 统计接口命中率
- [x] 记录热点预热效果

结果：

- `CacheClient` 已记录热点 key 频次、重建次数、重建耗时、锁等待时间
- `ShopServiceImpl` 已记录 `queryById` 请求 / 命中 / 未命中指标
- `ShopServiceImpl` 已记录预热尝试 / 成功 / miss 指标

相关文件：

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`

## P2 级任务

### 9. 运营能力

- [ ] 实现店铺每日 Top 买家
- [ ] 实现订阅到券提醒
- [ ] 实现开抢前预通知
- [ ] 实现营销触达名单

相关文件：

- 新增统计 service
- 新增通知 service
- 新增延迟任务

### 10. 探店与社交增强

- [x] 补完整博客发布链路
- [x] 补完整评论功能
- [x] 优化 feed 流分页体验
- [x] 增加点赞和关注的异常边界处理

结果：

- `BlogController.saveBlog()` 已恢复正确委托
- `BlogCommentsController` 已落地实现
- Feed 流滚动分页边界已修正
- 点赞 / 关注异常边界已补齐

相关文件：

- `src/main/java/com/hmdp/controller/BlogController.java`
- `src/main/java/com/hmdp/controller/BlogCommentsController.java`
- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java`

## 当前仓库中值得优先修正的点

- [x] `BlogController.saveBlog()` 目前没有调用 `blogService.saveBlog(blog)`
- [x] `VoucherOrderController.seckillVoucher()` 目前重复调用了两次 service
- [x] `BlogCommentsController` 目前还是空实现
- [x] `ShopTypeServiceImpl` 的缓存逻辑需要校验空列表场景

结果：

- 这 4 个仓库级高优先级缺口均已修复并有针对性回归覆盖

相关文件：

- `src/main/java/com/hmdp/controller/BlogController.java`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/main/java/com/hmdp/controller/BlogCommentsController.java`
- `src/main/java/com/hmdp/service/impl/ShopTypeServiceImpl.java`

## 推荐执行顺序

1. 先做分库分表准备，包括分片键、全局 ID 和路由抽象。
2. 再补秒杀链路里尚未完成的显式状态机、消息幂等和更完整的消息可靠性。
3. 然后补运营能力，例如提醒、预通知和营销触达。
4. 最后再决定是否继续保留 Redis Stream，还是迁移 Kafka。

## 验收标准

- 秒杀接口不会重复下单
- 热点商铺查询不会直接穿透 DB
- 非法 ID 请求不会击穿数据库
- 限流生效时能明确返回原因
- 异常消息可以恢复，不丢单
- 订单链路可以对账和补偿
