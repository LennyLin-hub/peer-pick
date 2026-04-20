package com.peerpick.service;

import com.peerpick.dto.Result;
import com.peerpick.entity.ShopType;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 */
public interface IShopTypeService extends IService<ShopType> {
    Result queryshopTypeList();
}
