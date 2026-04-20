package com.peerpick.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

@Data
@Component
@ConfigurationProperties(prefix = "peer-pick.operator")
public class OperatorAccessProperties {

    private Set<Long> userIds = new LinkedHashSet<>();

    public boolean isAllowed(Long userId) {
        return userId != null && userIds.contains(userId);
    }
}
