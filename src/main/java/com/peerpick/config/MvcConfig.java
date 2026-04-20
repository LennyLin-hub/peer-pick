package com.peerpick.config;

import com.peerpick.utils.LoginInterceptor;
import com.peerpick.utils.LoginRateLimitInterceptor;
import com.peerpick.utils.OperatorAccessInterceptor;
import com.peerpick.utils.RefreshTokenInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.annotation.Resource;

@Configuration
public class MvcConfig implements WebMvcConfigurer {

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private RateLimitProperties rateLimitProperties;
    @Resource
    private OperatorAccessProperties operatorAccessProperties;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // token刷新的拦截器，需要先于依赖 UserHolder 的拦截器执行
        registry.addInterceptor(new RefreshTokenInterceptor(stringRedisTemplate)).addPathPatterns("/**").order(0);
        // 登录、验证码、秒杀接口限流
        registry.addInterceptor(new LoginRateLimitInterceptor(stringRedisTemplate, rateLimitProperties))
                .addPathPatterns("/user/code", "/user/login", "/blog", "/blog-comments", "/voucher-order/seckill/**")
                .order(1);
        // 运营接口需要额外的白名单权限
        registry.addInterceptor(new OperatorAccessInterceptor(operatorAccessProperties))
                .addPathPatterns("/voucher-order/retry-ledger/**", "/voucher-order/admin/retry-ledger/**")
                .order(2);
        // 登录拦截器
        registry.addInterceptor(new LoginInterceptor())
                .excludePathPatterns(
                        "/shop/**",
                        "/voucher/**",
                        "/shop-type/**",
                        "/upload/**",
                        "/blog/hot",
                        "/user/code",
                        "/user/login"
                ).order(3);
    }
}
