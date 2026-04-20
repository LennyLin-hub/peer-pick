package com.peerpick.service.impl;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.peerpick.dto.Result;
import com.peerpick.entity.Shop;
import com.peerpick.mapper.ShopMapper;
import com.peerpick.service.IShopService;
import com.peerpick.utils.CacheClient;
import com.peerpick.utils.SystemConstants;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static com.peerpick.utils.RedisConstants.*;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    private static final String SHOP_QUERY_METRICS_KEY = "metrics:shop:queryById";
    private static final String SHOP_QUERY_METRIC_REQUESTS = "requests";
    private static final String SHOP_QUERY_METRIC_HITS = "hits";
    private static final String SHOP_QUERY_METRIC_MISSES = "misses";
    private static final String SHOP_PREHEAT_METRICS_KEY = "metrics:shop:preheat";
    private static final String SHOP_PREHEAT_METRIC_ATTEMPTS = "attempts";
    private static final String SHOP_PREHEAT_METRIC_SUCCESS = "success";
    private static final String SHOP_PREHEAT_METRIC_MISSES = "misses";
    private static final long SHOP_LOCAL_CACHE_TTL_SECONDS = 30L;
    private static final long SHOP_LOCAL_NULL_CACHE_TTL_SECONDS = 5L;
    private static final int SHOP_LOCAL_CACHE_MAX_SIZE = 2048;
    private static final long SHOP_BLOOM_FILTER_BITS = 1L << 24;
    private static final int SHOP_BLOOM_HASH_COUNT = 3;
    private static final int[] SHOP_BLOOM_SEEDS = {3, 5, 7};


    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CacheClient cacheClient;

    private final ConcurrentHashMap<Long, LocalShopCacheEntry> localShopCache = new ConcurrentHashMap<>();

    @PostConstruct
    private void initBloomFilter() {
        try {
            List<Shop> shops = lambdaQuery().select(Shop::getId).list();
            for (Shop shop : shops) {
                if (shop != null && shop.getId() != null) {
                    putShopIdToBloomFilter(shop.getId());
                }
            }
        } catch (Exception ignored) {
            // Bloom filter is a best-effort accelerator and must not block startup.
        }
    }

    @Override
    public Result queryById(Long id) {
        if (id == null || id <= 0 || !mightContainShopId(id)) {
            return Result.fail("店铺不存在");
        }
        recordQueryByIdRequest();
        LocalShopCacheEntry localCacheEntry = getLocalShopCacheEntry(id);
        if (localCacheEntry != null) {
            recordQueryByIdHit();
            return localCacheEntry.isPresent()
                    ? Result.ok(localCacheEntry.getShop())
                    : Result.fail("店铺不存在");
        }
        // 优先走逻辑过期缓存，命中后可直接返回，过期则由 CacheClient 触发重建
        Shop shop = cacheClient.queryWithLogicalExpire(
                CACHE_SHOP_KEY, id, Shop.class, this::loadShopById, CACHE_SHOP_TTL, TimeUnit.MINUTES
        );
        if (shop != null) {
            recordQueryByIdHit();
            cacheLocalShop(id, shop);
            return Result.ok(shop);
        }

        recordQueryByIdMiss();
        // 冷启动场景：缓存为空时，回源一次并补写逻辑过期缓存
        shop = loadShopById(id);
        if (shop == null) {
            cacheLocalShopMissing(id);
            return Result.fail("店铺不存在");
        }
        cacheClient.setWithLogicalExpire(CACHE_SHOP_KEY + id, shop, CACHE_SHOP_TTL, TimeUnit.MINUTES);
        cacheLocalShop(id, shop);
        return Result.ok(shop);
    }

    @Override
    @Transactional
    public boolean save(Shop entity) {
        boolean saved = persistShop(entity);
        if (saved && entity != null && entity.getId() != null) {
            putShopIdToBloomFilter(entity.getId());
            evictLocalShopCache(entity.getId());
        }
        return saved;
    }

    void saveShop2Redis(Long id, Long expireSeconds) {
        if (id == null || expireSeconds == null || expireSeconds <= 0) {
            return;
        }
        recordShopPreheatAttempt();
        Shop shop = loadShopById(id);
        if (shop == null) {
            recordShopPreheatMiss();
            cacheLocalShopMissing(id);
            return;
        }
        cacheClient.setWithLogicalExpire(CACHE_SHOP_KEY + id, shop, expireSeconds, TimeUnit.SECONDS);
        cacheLocalShop(id, shop, expireSeconds);
        recordShopPreheatSuccess();
    }

    protected Shop loadShopById(Long id) {
        return getById(id);
    }

    protected boolean persistShop(Shop entity) {
        return super.save(entity);
    }

    private void recordQueryByIdRequest() {
        incrementShopQueryMetric(SHOP_QUERY_METRIC_REQUESTS);
    }

    private void recordQueryByIdHit() {
        incrementShopQueryMetric(SHOP_QUERY_METRIC_HITS);
    }

    private void recordQueryByIdMiss() {
        incrementShopQueryMetric(SHOP_QUERY_METRIC_MISSES);
    }

    private void incrementShopQueryMetric(String metricField) {
        try {
            stringRedisTemplate.opsForHash().increment(SHOP_QUERY_METRICS_KEY, metricField, 1L);
        } catch (Exception ignored) {
            // Metrics are best-effort and must never break the query path.
        }
    }

    private void recordShopPreheatAttempt() {
        incrementShopPreheatMetric(SHOP_PREHEAT_METRIC_ATTEMPTS);
    }

    private void recordShopPreheatSuccess() {
        incrementShopPreheatMetric(SHOP_PREHEAT_METRIC_SUCCESS);
    }

    private void recordShopPreheatMiss() {
        incrementShopPreheatMetric(SHOP_PREHEAT_METRIC_MISSES);
    }

    private void incrementShopPreheatMetric(String metricField) {
        try {
            stringRedisTemplate.opsForHash().increment(SHOP_PREHEAT_METRICS_KEY, metricField, 1L);
        } catch (Exception ignored) {
            // Metrics are best-effort and must never break cache preheat.
        }
    }

    private LocalShopCacheEntry getLocalShopCacheEntry(Long id) {
        if (id == null) {
            return null;
        }
        LocalShopCacheEntry entry = localShopCache.get(id);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired()) {
            localShopCache.remove(id, entry);
            return null;
        }
        return entry;
    }

    private void cacheLocalShop(Long id, Shop shop) {
        cacheLocalShop(id, shop, SHOP_LOCAL_CACHE_TTL_SECONDS);
    }

    private void cacheLocalShop(Long id, Shop shop, long ttlSeconds) {
        if (id == null || shop == null || ttlSeconds <= 0) {
            return;
        }
        putLocalShopCache(id, LocalShopCacheEntry.present(shop, ttlSeconds));
    }

    private void cacheLocalShopMissing(Long id) {
        if (id == null) {
            return;
        }
        putLocalShopCache(id, LocalShopCacheEntry.missing(SHOP_LOCAL_NULL_CACHE_TTL_SECONDS));
    }

    private void evictLocalShopCache(Long id) {
        if (id != null) {
            localShopCache.remove(id);
        }
    }

    private void putLocalShopCache(Long id, LocalShopCacheEntry entry) {
        localShopCache.put(id, entry);
        trimLocalShopCache();
    }

    private boolean mightContainShopId(Long id) {
        for (int i = 0; i < SHOP_BLOOM_HASH_COUNT; i++) {
            long offset = bloomOffset(id, SHOP_BLOOM_SEEDS[i]);
            Boolean present = stringRedisTemplate.opsForValue().getBit(SHOP_BLOOM_FILTER_KEY, offset);
            if (!Boolean.TRUE.equals(present)) {
                return false;
            }
        }
        return true;
    }

    private void putShopIdToBloomFilter(Long id) {
        for (int i = 0; i < SHOP_BLOOM_HASH_COUNT; i++) {
            long offset = bloomOffset(id, SHOP_BLOOM_SEEDS[i]);
            stringRedisTemplate.opsForValue().setBit(SHOP_BLOOM_FILTER_KEY, offset, true);
        }
    }

    private long bloomOffset(Long id, int seed) {
        long hash = mix64(id ^ (seed * 0x9e3779b97f4a7c15L));
        return Long.remainderUnsigned(hash, SHOP_BLOOM_FILTER_BITS);
    }

    private long mix64(long value) {
        value ^= (value >>> 33);
        value *= 0xff51afd7ed558ccdL;
        value ^= (value >>> 33);
        value *= 0xc4ceb9fe1a85ec53L;
        value ^= (value >>> 33);
        return value;
    }

    private void trimLocalShopCache() {
        if (localShopCache.size() <= SHOP_LOCAL_CACHE_MAX_SIZE) {
            return;
        }
        for (Map.Entry<Long, LocalShopCacheEntry> cacheEntry : localShopCache.entrySet()) {
            if (localShopCache.size() <= SHOP_LOCAL_CACHE_MAX_SIZE) {
                break;
            }
            if (cacheEntry.getValue().isExpired()) {
                localShopCache.remove(cacheEntry.getKey(), cacheEntry.getValue());
            }
        }
        if (localShopCache.size() <= SHOP_LOCAL_CACHE_MAX_SIZE) {
            return;
        }
        Iterator<Long> iterator = localShopCache.keySet().iterator();
        while (localShopCache.size() > SHOP_LOCAL_CACHE_MAX_SIZE && iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private static class LocalShopCacheEntry {
        private final Shop shop;
        private final boolean present;
        private final long expireAtMillis;

        private LocalShopCacheEntry(Shop shop, boolean present, long ttlSeconds) {
            this.shop = shop;
            this.present = present;
            this.expireAtMillis = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(ttlSeconds);
        }

        static LocalShopCacheEntry present(Shop shop, long ttlSeconds) {
            return new LocalShopCacheEntry(shop, true, ttlSeconds);
        }

        static LocalShopCacheEntry missing(long ttlSeconds) {
            return new LocalShopCacheEntry(null, false, ttlSeconds);
        }

        boolean isPresent() {
            return present;
        }

        Shop getShop() {
            return shop;
        }

        boolean isExpired() {
            return System.currentTimeMillis() >= expireAtMillis;
        }
    }



    private Boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().
                setIfAbsent(key, "1", 10, TimeUnit.SECONDS);

        return BooleanUtil.isTrue(flag);
    }
    private void unLock(String key){
        stringRedisTemplate.delete(key);
    }
    //可以把前面缓存穿透的代码封装


    @Override
    @Transactional
    public Result update(Shop shop) {
        Long id = shop.getId();
        if (id == null) {
            return Result.fail("店铺id不能为空");
        }
        // 1.更新数据库
        updateById(shop);
        // 2.删除缓存
        stringRedisTemplate.delete(CACHE_SHOP_KEY + id);
        evictLocalShopCache(id);
        return Result.ok();
    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y) {
        // 1.判断是否需要根据坐标查询
        if (x == null || y == null) {
            // 不需要坐标查询，按数据库查询
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            // 返回数据


            System.out.println("返回的type/of/quershopByType的数据"+page.getRecords().toString());
            return Result.ok(page.getRecords());
        }

        // 2.计算分页参数
        int from = (current - 1) * SystemConstants.DEFAULT_PAGE_SIZE;
        int end = current * SystemConstants.DEFAULT_PAGE_SIZE;

        // 3.查询redis、按照距离排序、分页。结果：shopId、distance
        String key = SHOP_GEO_KEY + typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo() // GEOSEARCH key BYLONLAT x y BYRADIUS 10 WITHDISTANCE
                .search(
                        key,
                        GeoReference.fromCoordinate(x, y),
                        new Distance(5000),
                        RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end)
                );
        // 4.解析出id
        if (results == null) {
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        if (list.size() <= from) {
            // 没有下一页了，结束
            return Result.ok(Collections.emptyList());
        }
        // 4.1.截取 from ~ end的部分
        List<Long> ids = new ArrayList<>(list.size());
        Map<String, Distance> distanceMap = new HashMap<>(list.size());
        list.stream().skip(from).forEach(result -> {
            // 4.2.获取店铺id
            String shopIdStr = result.getContent().getName();
            ids.add(Long.valueOf(shopIdStr));
            // 4.3.获取距离
            Distance distance = result.getDistance();
            distanceMap.put(shopIdStr, distance);
        });
        // 5.根据id查询Shop
        String idStr = StrUtil.join(",", ids);
        List<Shop> shops = query().in("id", ids).last("ORDER BY FIELD(id," + idStr + ")").list();
        for (Shop shop : shops) {
            shop.setDistance(distanceMap.get(shop.getId().toString()).getValue());
        }
        // 6.返回
        return Result.ok(shops);
    }
}
