local voucherId = ARGV[1]
local userId = ARGV[2]
local stockKeyPrefix = ARGV[3]
local orderKeyPrefix = ARGV[4]

local stockKey = stockKeyPrefix .. voucherId
local orderKey = orderKeyPrefix .. voucherId

local removed = redis.call('SREM', orderKey, userId)
if removed == 1 then
    redis.call('INCRBY', stockKey, 1)
end

return removed
