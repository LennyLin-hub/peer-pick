
local voucherId = ARGV[1]
local userId = ARGV[2]
local orderId = ARGV[3]
local reservationIndexKey = ARGV[4]
local reservationDetailPrefix = ARGV[5]
local reservationTtlMillis = tonumber(ARGV[6])

local stockKey = "seckill:stock:" .. voucherId
local orderKey = "seckill:order:" .. voucherId
local reservationDetailKey = reservationDetailPrefix .. orderId

-- 判断库存是否充足（不足，返回 1）
if (tonumber(redis.call('GET', stockKey)) <= 0) then
return 1;
end;

-- 判断用户是否下单（重复下单，返回 2）
if (redis.call('SISMEMBER', orderKey, userId) == 1) then
return 2;
end;

-- 下单成功：扣减库存、保存用户。
redis.call('INCRBY', stockKey, -1);
redis.call('SADD', orderKey, userId);
local timeParts = redis.call('TIME')
local nowMillis = tonumber(timeParts[1]) * 1000 + math.floor(tonumber(timeParts[2]) / 1000)
redis.call('HSET', reservationDetailKey, 'voucherId', voucherId, 'userId', userId)
redis.call('PEXPIRE', reservationDetailKey, reservationTtlMillis)
redis.call('ZADD', reservationIndexKey, nowMillis, orderId)
-- 发送消息到 stream.orders 队列中（*：消息的唯一ID 由 Redis 自动生成）：XADD stream.orders * key field ...
redis.call('XADD', 'stream.orders', '*', 'userId', userId, 'voucherId', voucherId, 'id', orderId);
return 0;
