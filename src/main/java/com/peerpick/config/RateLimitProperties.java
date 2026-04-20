package com.peerpick.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Data
@Component
@ConfigurationProperties(prefix = "peer-pick.rate-limit")
public class RateLimitProperties {

    private Set<String> whitelistIps = new LinkedHashSet<>();
    private Set<Long> whitelistUserIds = new LinkedHashSet<>();
    private Map<String, Rule> rules = new LinkedHashMap<>();

    public boolean isWhitelistedIp(String ip) {
        return ip != null && whitelistIps.contains(ip);
    }

    public boolean isWhitelistedUser(Long userId) {
        return userId != null && whitelistUserIds.contains(userId);
    }

    public RateLimitRuleConfig resolve(String ruleKey, long defaultLimit, long defaultWindowSeconds) {
        Rule rule = rules.get(ruleKey);
        if (rule == null) {
            return new RateLimitRuleConfig(defaultLimit, defaultWindowSeconds);
        }
        long limit = rule.getLimit() == null ? defaultLimit : rule.getLimit();
        long windowSeconds = rule.getWindowSeconds() == null ? defaultWindowSeconds : rule.getWindowSeconds();
        return new RateLimitRuleConfig(limit, windowSeconds);
    }

    @Data
    public static class Rule {
        private Long limit;
        private Long windowSeconds;
    }

    @Data
    public static class RateLimitRuleConfig {
        private final long limit;
        private final long windowSeconds;
    }
}
