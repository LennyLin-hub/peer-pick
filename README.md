# Peer Pick

基于 Spring Boot 3 + Redis 的社交点评平台，实现用户认证、商铺管理、优惠券秒杀、关注与博客等功能。

## 技术栈

- Java 17 / Spring Boot 3.4
- MyBatis-Plus / MySQL
- Redis / Redisson（分布式锁）
- Lua 脚本（秒杀原子操作）

## 主要功能

- **用户体系**：手机号登录、Token 刷新、登录限流
- **商铺模块**：商铺类型查询、商铺详情缓存
- **优惠券**：普通券发放、秒杀券下单（Redis + Lua 保证原子性）、订单分库
- **社交功能**：关注/取关、Feed 流推送、博客点赞与评论
- **基础工具**：通用缓存客户端、分布式锁、ID 生成器

## 快速开始

1. 创建数据库 `peer_pick`，执行 `src/main/resources/db/peer-pick.sql`
2. 修改 `src/main/resources/application.yaml` 中的数据库和 Redis 连接信息
3. 启动：`mvn spring-boot:run`

## 项目结构

```
src/main/java/com/peerpick/
├── config/       # 配置类（Redisson、限流、分片等）
├── controller/   # REST 接口
├── dto/          # 数据传输对象
├── entity/       # 数据库实体
├── mapper/       # MyBatis Mapper
├── order/        # 订单分库与幂等
├── service/      # 业务逻辑
└── utils/        # 工具类
```
