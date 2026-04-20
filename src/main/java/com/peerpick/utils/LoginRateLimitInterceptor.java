package com.peerpick.utils;

import cn.hutool.json.JSONUtil;
import com.peerpick.config.RateLimitProperties;
import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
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

/**
 * 登录与接口限流拦截器
 * <p>
 * 基于 Redis 计数器的滑动窗口限流，按 IP 或用户维度对敏感接口进行频率控制。
 * 支持通过 {@link RateLimitProperties} 动态调整限流阈值和白名单。
 */
@Slf4j
public class LoginRateLimitInterceptor implements HandlerInterceptor {

    // Redis 限流 key 前缀
    private static final String RATE_LIMIT_PREFIX = "rl:";

    // 验证码：单 IP 60 秒内最多 5 次
    private static final RateLimitRule CODE_RULE = new RateLimitRule(
            "user:code",
            5,
            60,
            RateLimitDimension.IP,
            "验证码请求过于频繁，请稍后再试"
    );
    // 登录：单 IP 60 秒内最多 10 次
    private static final RateLimitRule LOGIN_RULE = new RateLimitRule(
            "user:login",
            10,
            60,
            RateLimitDimension.IP,
            "登录请求过于频繁，请稍后再试"
    );
    // 发布博客：单用户 60 秒内最多 6 次
    private static final RateLimitRule BLOG_POST_RULE = new RateLimitRule(
            "blog:post",
            6,
            60,
            RateLimitDimension.USER,
            "发布内容过于频繁，请稍后再试"
    );
    // 评论：单用户 60 秒内最多 12 次
    private static final RateLimitRule BLOG_COMMENT_RULE = new RateLimitRule(
            "blog:comment",
            12,
            60,
            RateLimitDimension.USER,
            "评论内容过于频繁，请稍后再试"
    );
    // 秒杀 IP 维度：单 IP 10 秒内最多 20 次
    private static final RateLimitRule SECKILL_IP_RULE = new RateLimitRule(
            "voucher-order:seckill:ip",
            20,
            10,
            RateLimitDimension.IP,
            "当前IP秒杀请求过于频繁，请稍后再试"
    );
    // 秒杀用户维度：单用户 10 秒内最多 3 次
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

    /**
     * 请求前置处理：对匹配的 URI 执行限流检查
     * <p>
     * 流程：解析规则 → 白名单放行 → 逐条检查限流 → 超限则返回 429
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 根据请求 URI 查找匹配的限流规则
        List<RateLimitRule> rules = resolveRules(request.getRequestURI());
        if (rules.isEmpty()) {
            return true;
        }
        // 白名单直接放行
        if (isWhitelisted(request)) {
            log.debug("rate limit bypassed by whitelist, uri={}, ip={}, userId={}",
                    request.getRequestURI(), resolveClientIp(request), resolveUserId());
            return true;
        }
        try {
            // 逐条规则检查，任一超限即拒绝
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
            // 限流检查异常时放行，避免影响正常业务
            log.debug("login rate limit check failed, allow request to proceed", e);
        }
        return true;
    }

    /** 根据请求 URI 匹配对应的限流规则，未匹配则返回空列表 */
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

    /**
     * 对单条限流规则执行 Redis 计数器检查
     * <p>
     * 使用固定窗口计数器：以时间窗口分桶，key 格式为
     * {@code rl:{ruleKey}:{subject}:{uri}:{windowBucket}}。
     * 首次访问时设置过期时间，超限则拒绝。
     */
    private RateLimitCheckResult applyRule(HttpServletRequest request, RateLimitRule rule) {
        // 根据维度（IP / 用户）解析被限流主体
        String subject = resolveSubject(request, rule.dimension);
        if (subject == null) {
            return RateLimitCheckResult.allowed();
        }
        // 合并配置文件中的动态阈值
        RateLimitProperties.RateLimitRuleConfig effectiveRule =
                rateLimitProperties.resolve(rule.key, rule.limit, rule.windowSeconds);
        String requestUri = request.getRequestURI();
        // 计算当前所属的时间窗口桶，实现固定窗口限流
        String windowBucket = String.valueOf(System.currentTimeMillis() / 1000 / effectiveRule.getWindowSeconds());
        String key = RATE_LIMIT_PREFIX + rule.key + ":" + subject + ":" + requestUri + ":" + windowBucket;
        // Redis 原子递增
        Long count = stringRedisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            // 首次请求设置过期时间，防止 key 永久残留
            stringRedisTemplate.expire(key, effectiveRule.getWindowSeconds(), TimeUnit.SECONDS);
        }
        if (count != null && count > effectiveRule.getLimit()) {
            return RateLimitCheckResult.rejected(count);
        }
        return RateLimitCheckResult.allowed(count);
    }

    /** 检查请求 IP 或用户 ID 是否在白名单中 */
    private boolean isWhitelisted(HttpServletRequest request) {
        String clientIp = resolveClientIp(request);
        if (rateLimitProperties.isWhitelistedIp(clientIp)) {
            return true;
        }
        Long userId = resolveUserId();
        return rateLimitProperties.isWhitelistedUser(userId);
    }

    /** 根据限流维度返回被限流主体标识：IP 维度返回客户端 IP，USER 维度返回用户 ID */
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

    /** 返回 429 状态码及 JSON 格式的错误信息 */
    private void renderTooManyRequests(HttpServletResponse response, String reason) throws IOException {
        response.setStatus(429);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(Result.fail(reason)));
    }

    /** 限流维度枚举 */
    private enum RateLimitDimension {
        IP,
        USER
    }

    /** 限流规则定义 */
    private static class RateLimitRule {
        /** 规则标识，用于 Redis key 拼接和配置属性匹配 */
        private final String key;
        /** 时间窗口内允许的最大请求数 */
        private final long limit;
        /** 时间窗口大小（秒） */
        private final long windowSeconds;
        /** 限流维度，按 IP 或用户 ID 计数 */
        private final RateLimitDimension dimension;
        /** 超限时返回给客户端的提示信息 */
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

    /** 限流检查结果，携带是否允许及当前计数 */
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
