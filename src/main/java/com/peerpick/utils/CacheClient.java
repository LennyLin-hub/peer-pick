package com.peerpick.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

import static com.peerpick.utils.RedisConstants.CACHE_NULL_TTL;
import static com.peerpick.utils.RedisConstants.CACHE_SHOP_KEY;
import static com.peerpick.utils.RedisConstants.LOCK_SHOP_KEY;

@Slf4j
@Component
public class CacheClient {

    static final String CACHE_METRICS_KEY = "metrics:cache:client";
    static final String CACHE_HOTSPOT_METRICS_KEY = "metrics:cache:hotspot";
    private static final String CACHE_METRIC_REQUESTS_SUFFIX = "requests";
    private static final String CACHE_METRIC_HITS_SUFFIX = "hits";
    private static final String CACHE_METRIC_NULL_HITS_SUFFIX = "nullHits";
    private static final String CACHE_METRIC_MISSES_SUFFIX = "misses";
    private static final String CACHE_METRIC_REBUILDS_SUFFIX = "rebuilds";
    private static final String CACHE_METRIC_REBUILD_DURATION_MS_SUFFIX = "rebuildDurationMs";
    private static final String CACHE_METRIC_LOCK_WAIT_MS_SUFFIX = "lockWaitMs";

    private final StringRedisTemplate stringRedisTemplate;
    private final Executor cacheRebuildExecutor;
    private final LongSupplier nanoTimeSupplier;

    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);

    public CacheClient(StringRedisTemplate stringRedisTemplate) {
        this(stringRedisTemplate, CACHE_REBUILD_EXECUTOR, System::nanoTime);
    }

    CacheClient(StringRedisTemplate stringRedisTemplate, Executor cacheRebuildExecutor, LongSupplier nanoTimeSupplier) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.cacheRebuildExecutor = cacheRebuildExecutor;
        this.nanoTimeSupplier = nanoTimeSupplier;
    }

    public void set(String key, Object value, Long time, TimeUnit unit) {
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, unit);
    }

    public void setWithLogicalExpire(String key, Object value, Long time, TimeUnit unit) {
        // 设置逻辑过期
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        // 写入Redis
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));
    }

    public <R,ID> R queryWithPassThrough(
            String keyPrefix, ID id, Class<R> type, Function<ID, R> dbFallback, Long time, TimeUnit unit){
        String key = keyPrefix + id;
        recordCacheRequest(keyPrefix);
        recordHotspotKey(keyPrefix, key);
        // 1.从redis查询商铺缓存
        String json = stringRedisTemplate.opsForValue().get(key);
        // 2.判断是否存在
        if (StrUtil.isNotBlank(json)) {
            // 3.存在，直接返回
            recordCacheHit(keyPrefix, false);
            return JSONUtil.toBean(json, type);
        }
        // 判断命中的是否是空值
        if (json != null) {
            // 返回一个错误信息
            recordCacheHit(keyPrefix, true);
            return null;
        }

        recordCacheMiss(keyPrefix);
        // 4.不存在，根据id查询数据库
        R r = dbFallback.apply(id);
        // 5.不存在，返回错误
        if (r == null) {
            // 将空值写入redis
            stringRedisTemplate.opsForValue().set(key, "", CACHE_NULL_TTL, TimeUnit.MINUTES);
            // 返回错误信息
            return null;
        }
        // 6.存在，写入redis
        this.set(key, r, time, unit);
        return r;
    }

    public <R, ID> R queryWithLogicalExpire(
            String keyPrefix, ID id, Class<R> type, Function<ID, R> dbFallback, Long time, TimeUnit unit) {
        String key = keyPrefix + id;
        recordHotspotKey(keyPrefix, key);
        // 1.从redis查询商铺缓存
        String json = stringRedisTemplate.opsForValue().get(key);
        // 2.判断是否存在
        if (StrUtil.isBlank(json)) {
            // 3.不存在，直接返回
            return null;
        }
        // 4.命中，需要先把json反序列化为对象
        RedisData redisData = JSONUtil.toBean(json, RedisData.class);
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();
        // 5.判断是否过期
        if(expireTime.isAfter(LocalDateTime.now())) {
            // 5.1.未过期，直接返回店铺信息
            return r;
        }
        // 5.2.已过期，需要缓存重建
        // 6.缓存重建
        // 6.1.获取互斥锁
        String lockKey = LOCK_SHOP_KEY + id;
        boolean isLock = tryLock(lockKey);
        // 6.2.判断是否获取锁成功
        if (isLock){
            // 6.3.成功，开启独立线程，实现缓存重建
            cacheRebuildExecutor.execute(() -> {
                long rebuildStartNanos = currentTimeNanos();
                try {
                    // 查询数据库
                    R newR = dbFallback.apply(id);
                    // 重建缓存
                    this.setWithLogicalExpire(key, newR, time, unit);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }finally {
                    recordCacheRebuild(keyPrefix, rebuildStartNanos);
                    // 释放锁
                    unlock(lockKey);
                }
            });
        }
        // 6.4.返回过期的商铺信息
        return r;
    }

    public <R, ID> R queryWithMutex(
            String keyPrefix, ID id, Class<R> type, Function<ID, R> dbFallback, Long time, TimeUnit unit) {
        return queryWithMutex(keyPrefix, id, type, dbFallback, time, unit, 0L);
    }

    private <R, ID> R queryWithMutex(
            String keyPrefix, ID id, Class<R> type, Function<ID, R> dbFallback, Long time, TimeUnit unit,
            long lockWaitStartNanos) {
        String key = keyPrefix + id;
        recordCacheRequest(keyPrefix);
        recordHotspotKey(keyPrefix, key);
        // 1.从redis查询商铺缓存
        String shopJson = stringRedisTemplate.opsForValue().get(key);
        // 2.判断是否存在
        if (StrUtil.isNotBlank(shopJson)) {
            // 3.存在，直接返回
            recordCacheHit(keyPrefix, false);
            recordCacheLockWait(keyPrefix, lockWaitStartNanos);
            return JSONUtil.toBean(shopJson, type);
        }
        // 判断命中的是否是空值
        if (shopJson != null) {
            // 返回一个错误信息
            recordCacheHit(keyPrefix, true);
            recordCacheLockWait(keyPrefix, lockWaitStartNanos);
            return null;
        }

        recordCacheMiss(keyPrefix);
        // 4.实现缓存重建
        // 4.1.获取互斥锁
        String lockKey = LOCK_SHOP_KEY + id;
        R r = null;
        boolean rebuildStarted = false;
        long rebuildStartNanos = 0L;
        try {
            boolean isLock = tryLock(lockKey);
            // 4.2.判断是否获取成功
            if (!isLock) {
                // 4.3.获取锁失败，休眠并重试
                long contentionStartNanos = lockWaitStartNanos > 0L ? lockWaitStartNanos : currentTimeNanos();
                Thread.sleep(50);
                return queryWithMutex(keyPrefix, id, type, dbFallback, time, unit, contentionStartNanos);
            }
            recordCacheLockWait(keyPrefix, lockWaitStartNanos);
            rebuildStarted = true;
            rebuildStartNanos = currentTimeNanos();
            // 4.4.获取锁成功，根据id查询数据库
            r = dbFallback.apply(id);
            // 5.不存在，返回错误
            if (r == null) {
                // 将空值写入redis
                stringRedisTemplate.opsForValue().set(key, "", CACHE_NULL_TTL, TimeUnit.MINUTES);
                // 返回错误信息
                return null;
            }
            // 6.存在，写入redis
            this.set(key, r, time, unit);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }finally {
            if (rebuildStarted) {
                recordCacheRebuild(keyPrefix, rebuildStartNanos);
            }
            // 7.释放锁
            unlock(lockKey);
        }
        // 8.返回
        return r;
    }

    private boolean tryLock(String key) {
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    private void recordCacheRequest(String keyPrefix) {
        incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_REQUESTS_SUFFIX));
    }

    private void recordCacheHit(String keyPrefix, boolean nullPlaceholderHit) {
        incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_HITS_SUFFIX));
        if (nullPlaceholderHit) {
            incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_NULL_HITS_SUFFIX));
        }
    }

    private void recordCacheMiss(String keyPrefix) {
        incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_MISSES_SUFFIX));
    }

    private void recordCacheRebuild(String keyPrefix, long rebuildStartNanos) {
        incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_REBUILDS_SUFFIX));
        long rebuildDurationMillis = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(currentTimeNanos() - rebuildStartNanos));
        incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_REBUILD_DURATION_MS_SUFFIX), rebuildDurationMillis);
    }

    private void recordCacheLockWait(String keyPrefix, long lockWaitStartNanos) {
        if (lockWaitStartNanos <= 0L) {
            return;
        }
        long lockWaitMillis = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(currentTimeNanos() - lockWaitStartNanos));
        incrementMetric(buildMetricField(keyPrefix, CACHE_METRIC_LOCK_WAIT_MS_SUFFIX), lockWaitMillis);
    }

    private void incrementMetric(String field) {
        incrementMetric(field, 1L);
    }

    private void incrementMetric(String field, long delta) {
        try {
            stringRedisTemplate.opsForHash().increment(CACHE_METRICS_KEY, field, delta);
        } catch (Exception e) {
            log.debug("Failed to record cache metric for field {}", field, e);
        }
    }

    private void recordHotspotKey(String keyPrefix, String key) {
        if (!shouldTrackHotspotKey(keyPrefix) || StrUtil.isBlank(key)) {
            return;
        }
        try {
            stringRedisTemplate.opsForHash().increment(CACHE_HOTSPOT_METRICS_KEY, key, 1L);
        } catch (Exception e) {
            log.debug("Failed to record cache hotspot for key {}", key, e);
        }
    }

    private boolean shouldTrackHotspotKey(String keyPrefix) {
        return StrUtil.equals(keyPrefix, CACHE_SHOP_KEY);
    }

    private long currentTimeNanos() {
        return nanoTimeSupplier.getAsLong();
    }

    private String buildMetricField(String keyPrefix, String suffix) {
        String metricPrefix = StrUtil.removeSuffix(StrUtil.blankToDefault(keyPrefix, "unknown"), ":");
        return metricPrefix + ":" + suffix;
    }

    private void unlock(String key) {
        stringRedisTemplate.delete(key);
    }
}
