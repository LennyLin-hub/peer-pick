package com.hmdp.utils;

import cn.hutool.json.JSONUtil;
import com.hmdp.config.RateLimitProperties;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
public class LoginRateLimitInterceptor implements HandlerInterceptor {

    private static final String RATE_LIMIT_PREFIX = "rl:";
    private static final RateLimitRule CODE_RULE = new RateLimitRule(
            "user:code",
            5,
            60,
            RateLimitDimension.IP,
            "验证码请求过于频繁，请稍后再试"
    );
    private static final RateLimitRule LOGIN_RULE = new RateLimitRule(
            "user:login",
            10,
            60,
            RateLimitDimension.IP,
            "登录请求过于频繁，请稍后再试"
    );
    private static final RateLimitRule BLOG_POST_RULE = new RateLimitRule(
            "blog:post",
            6,
            60,
            RateLimitDimension.USER,
            "发布内容过于频繁，请稍后再试"
    );
    private static final RateLimitRule BLOG_COMMENT_RULE = new RateLimitRule(
            "blog:comment",
            12,
            60,
            RateLimitDimension.USER,
            "评论内容过于频繁，请稍后再试"
    );
    private static final RateLimitRule SECKILL_IP_RULE = new RateLimitRule(
            "voucher-order:seckill:ip",
            20,
            10,
            RateLimitDimension.IP,
            "当前IP秒杀请求过于频繁，请稍后再试"
    );
    private static final RateLimitRule SECKILL_USER_RULE = new RateLimitRule(
            "voucher-order:seckill:user",
            3,
            10,
            RateLimitDimension.USER,
            "当前账号秒杀请求过于频繁，请稍后再试"
    );

    private final StringRedisTemplate stringRedisTemplate;
    private final RateLimitProperties rateLimitProperties;

    public LoginRateLimitInterceptor(StringRedisTemplate stringRedisTemplate) {
        this(stringRedisTemplate, new RateLimitProperties());
    }

    public LoginRateLimitInterceptor(StringRedisTemplate stringRedisTemplate, RateLimitProperties rateLimitProperties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.rateLimitProperties = rateLimitProperties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        List<RateLimitRule> rules = resolveRules(request.getRequestURI());
        if (rules.isEmpty()) {
            return true;
        }
        if (isWhitelisted(request)) {
            log.debug("rate limit bypassed by whitelist, uri={}, ip={}, userId={}",
                    request.getRequestURI(), resolveClientIp(request), resolveUserId());
            return true;
        }
        try {
            for (RateLimitRule rule : rules) {
                RateLimitCheckResult result = applyRule(request, rule);
                if (!result.allowed) {
                    log.warn("rate limit rejected, rule={}, uri={}, ip={}, userId={}, count={}, limit={}, reason={}",
                            rule.key, request.getRequestURI(), resolveClientIp(request), resolveUserId(),
                            result.count, rule.limit, rule.rejectMessage);
                    renderTooManyRequests(response, rule.rejectMessage);
                    return false;
                }
            }
        } catch (Exception e) {
            log.debug("login rate limit check failed, allow request to proceed", e);
        }
        return true;
    }

    private List<RateLimitRule> resolveRules(String requestUri) {
        if (requestUri == null) {
            return Collections.emptyList();
        }
        if ("/user/code".equals(requestUri)) {
            return Collections.singletonList(CODE_RULE);
        }
        if ("/user/login".equals(requestUri)) {
            return Collections.singletonList(LOGIN_RULE);
        }
        if ("/blog".equals(requestUri)) {
            return Collections.singletonList(BLOG_POST_RULE);
        }
        if ("/blog-comments".equals(requestUri)) {
            return Collections.singletonList(BLOG_COMMENT_RULE);
        }
        if (requestUri.startsWith("/voucher-order/seckill/")) {
            List<RateLimitRule> rules = new ArrayList<>(2);
            rules.add(SECKILL_IP_RULE);
            if (resolveUserId() != null) {
                rules.add(SECKILL_USER_RULE);
            }
            return rules;
        }
        return Collections.emptyList();
    }

    private RateLimitCheckResult applyRule(HttpServletRequest request, RateLimitRule rule) {
        String subject = resolveSubject(request, rule.dimension);
        if (subject == null) {
            return RateLimitCheckResult.allowed();
        }
        RateLimitProperties.RateLimitRuleConfig effectiveRule =
                rateLimitProperties.resolve(rule.key, rule.limit, rule.windowSeconds);
        String requestUri = request.getRequestURI();
        String windowBucket = String.valueOf(System.currentTimeMillis() / 1000 / effectiveRule.getWindowSeconds());
        String key = RATE_LIMIT_PREFIX + rule.key + ":" + subject + ":" + requestUri + ":" + windowBucket;
        Long count = stringRedisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            stringRedisTemplate.expire(key, effectiveRule.getWindowSeconds(), TimeUnit.SECONDS);
        }
        if (count != null && count > effectiveRule.getLimit()) {
            return RateLimitCheckResult.rejected(count);
        }
        return RateLimitCheckResult.allowed(count);
    }

    private boolean isWhitelisted(HttpServletRequest request) {
        String clientIp = resolveClientIp(request);
        if (rateLimitProperties.isWhitelistedIp(clientIp)) {
            return true;
        }
        Long userId = resolveUserId();
        return rateLimitProperties.isWhitelistedUser(userId);
    }

    private String resolveSubject(HttpServletRequest request, RateLimitDimension dimension) {
        if (dimension == RateLimitDimension.IP) {
            return resolveClientIp(request);
        }
        Long userId = resolveUserId();
        return userId == null ? null : userId.toString();
    }

    private Long resolveUserId() {
        UserDTO user = UserHolder.getUser();
        return user == null ? null : user.getId();
    }

    private String resolveClientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    private void renderTooManyRequests(HttpServletResponse response, String reason) throws IOException {
        response.setStatus(429);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(Result.fail(reason)));
    }

    private enum RateLimitDimension {
        IP,
        USER
    }

    private static class RateLimitRule {
        private final String key;
        private final long limit;
        private final long windowSeconds;
        private final RateLimitDimension dimension;
        private final String rejectMessage;

        private RateLimitRule(String key,
                              long limit,
                              long windowSeconds,
                              RateLimitDimension dimension,
                              String rejectMessage) {
            this.key = key;
            this.limit = limit;
            this.windowSeconds = windowSeconds;
            this.dimension = dimension;
            this.rejectMessage = rejectMessage;
        }
    }

    private static class RateLimitCheckResult {
        private final boolean allowed;
        private final Long count;

        private RateLimitCheckResult(boolean allowed, Long count) {
            this.allowed = allowed;
            this.count = count;
        }

        private static RateLimitCheckResult allowed() {
            return new RateLimitCheckResult(true, null);
        }

        private static RateLimitCheckResult allowed(Long count) {
            return new RateLimitCheckResult(true, count);
        }

        private static RateLimitCheckResult rejected(Long count) {
            return new RateLimitCheckResult(false, count);
        }
    }
}
