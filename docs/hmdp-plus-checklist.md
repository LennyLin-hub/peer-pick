# 黑马点评升级版细化清单

这个清单按“能直接改代码”的粒度拆分，便于逐项落地。

## P0 级任务

### 1. 技术栈升级

- [ ] 将 Spring Boot 升级到 3.x
- [ ] 将 Java 版本升级到 17+
- [ ] 检查并替换 `javax.*` 为 `jakarta.*`
- [ ] 升级 MyBatis Plus、Redis、Redisson、Jackson 等依赖
- [ ] 验证启动类、配置类、过滤器、拦截器是否兼容新版本

相关文件：

- `pom.xml`
- `src/main/java/com/hmdp/HmDianPingApplication.java`
- `src/main/java/com/hmdp/config/MvcConfig.java`

### 2. 入口限流

- [ ] 增加统一限流组件
- [ ] 按 IP、用户、接口维度限流
- [ ] 给秒杀接口设置更严格的阈值
- [ ] 给验证码和登录接口加防刷保护
- [ ] 增加拒绝原因和限流日志

相关文件：

- 新增限流拦截器或网关组件
- `src/main/java/com/hmdp/config/MvcConfig.java`
- `src/main/java/com/hmdp/controller/UserController.java`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`

### 3. 秒杀可靠性闭环

- [ ] 把秒杀订单状态设计成可追踪状态机
- [ ] 补充订单创建失败后的补偿逻辑
- [ ] 设计消息/事件去重键
- [ ] 增加订单对账任务
- [ ] 对 pending 消息和失败消息做恢复
- [ ] 增加库存与订单的一致性检查

相关文件：

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/main/resources/seckill.lua`

### 4. 缓存体系升级

- [ ] 给热点商铺加本地缓存
- [ ] 引入布隆过滤器拦截非法 ID
- [ ] 对商铺详情做缓存预热
- [ ] 把逻辑过期与异步重建变成默认策略
- [ ] 增加缓存命中率统计
- [ ] 增加空值命中统计

相关文件：

- `src/main/java/com/hmdp/utils/CacheClient.java`
- `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java`
- `src/main/java/com/hmdp/utils/RedisConstants.java`

## P1 级任务

### 5. 消息可靠性

- [ ] 如果继续使用 Redis Stream，补 pending list 恢复
- [ ] 如果迁移 Kafka，补生产确认、消费确认、重试和死信队列
- [ ] 增加消息幂等判断
- [ ] 增加消费失败后的补偿入口
- [ ] 增加消息处理日志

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

- [ ] 增加 Redis 与数据库对账流程
- [ ] 增加失败订单回滚或重试
- [ ] 增加补偿任务定时扫描
- [ ] 增加异常订单人工修复入口

相关文件：

- `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java`
- 新增对账 service / task

### 8. 缓存和热点观测

- [ ] 统计热点 key
- [ ] 统计缓存重建次数和耗时
- [ ] 统计锁等待时间
- [ ] 统计接口命中率
- [ ] 记录热点预热效果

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

- [ ] 补完整博客发布链路
- [ ] 补完整评论功能
- [ ] 优化 feed 流分页体验
- [ ] 增加点赞和关注的异常边界处理

相关文件：

- `src/main/java/com/hmdp/controller/BlogController.java`
- `src/main/java/com/hmdp/controller/BlogCommentsController.java`
- `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java`

## 当前仓库中值得优先修正的点

- [ ] `BlogController.saveBlog()` 目前没有调用 `blogService.saveBlog(blog)`
- [ ] `VoucherOrderController.seckillVoucher()` 目前重复调用了两次 service
- [ ] `BlogCommentsController` 目前还是空实现
- [ ] `ShopTypeServiceImpl` 的缓存逻辑需要校验空列表场景

相关文件：

- `src/main/java/com/hmdp/controller/BlogController.java`
- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/main/java/com/hmdp/controller/BlogCommentsController.java`
- `src/main/java/com/hmdp/service/impl/ShopTypeServiceImpl.java`

## 推荐执行顺序

1. 先改秒杀链路。
2. 再补缓存体系。
3. 再加入口限流。
4. 最后做分库分表、观测和运营能力。

## 验收标准

- 秒杀接口不会重复下单
- 热点商铺查询不会直接穿透 DB
- 非法 ID 请求不会击穿数据库
- 限流生效时能明确返回原因
- 异常消息可以恢复，不丢单
- 订单链路可以对账和补偿
