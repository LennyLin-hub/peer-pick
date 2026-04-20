package com.peerpick.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.peerpick.dto.Result;
import com.peerpick.entity.ShopType;
import com.peerpick.mapper.ShopTypeMapper;
import com.peerpick.service.IShopTypeService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.peerpick.utils.RedisConstants.CACHE_SHOPTYPE_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 */
@Service
public class ShopTypeServiceImpl extends ServiceImpl
        <ShopTypeMapper, ShopType> implements IShopTypeService {
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public Result queryshopTypeList(){
        String key = CACHE_SHOPTYPE_KEY;
        List<String> cacheList = stringRedisTemplate.opsForList().range(key, 0, -1);
        List<ShopType> cachedShopTypes = deserializeShopTypes(cacheList);
        if (!cachedShopTypes.isEmpty()) {
            return Result.ok(cachedShopTypes);
        }

        List<ShopType> typeList = loadShopTypeList();
        if (typeList == null || typeList.isEmpty()) {
            return Result.fail("不存在分类");
        }

        cacheShopTypes(key, typeList);
        return Result.ok(typeList);
    }

    protected List<ShopType> loadShopTypeList() {
        return query().orderByAsc("sort").list();
    }

    private List<ShopType> deserializeShopTypes(List<String> cacheList) {
        if (cacheList == null || cacheList.isEmpty()) {
            return Collections.emptyList();
        }
        List<ShopType> shopTypes = new ArrayList<>(cacheList.size());
        for (String cacheValue : cacheList) {
            shopTypes.add(JSONUtil.toBean(cacheValue, ShopType.class));
        }
        return shopTypes;
    }

    private void cacheShopTypes(String key, List<ShopType> typeList) {
        List<String> cacheValues = new ArrayList<>(typeList.size());
        for (ShopType shopType : typeList) {
            cacheValues.add(JSONUtil.toJsonStr(shopType));
        }
        stringRedisTemplate.opsForList().rightPushAll(key, cacheValues);
    }
}
