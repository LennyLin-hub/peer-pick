package com.peerpick.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.peerpick.dto.LoginFormDTO;
import com.peerpick.dto.Result;
import com.peerpick.entity.User;

import jakarta.servlet.http.HttpSession;

/**
 * <p>
 *  服务类
 * </p>
 *
 */
public interface IUserService extends IService<User> {

    Result sendCode(String phone, HttpSession session);

    Result login(LoginFormDTO loginForm, HttpSession session);

    Result sign();

    Result signCount();

}
