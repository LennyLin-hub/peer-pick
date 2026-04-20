package com.peerpick.utils;

import com.peerpick.config.RateLimitProperties;
import com.peerpick.dto.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoginRateLimitInterceptorTest {

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void preHandleAllowsCodeRequestsWithinLimit() throws Exception {
        Fixture fixture = createFixture(1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/user/code"), response, new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations).increment(any(String.class));
        verify(fixture.stringRedisTemplate).expire(any(String.class), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    void preHandleRejectsCodeRequestsAfterLimit() throws Exception {
        Fixture fixture = createFixture(6L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/user/code"), response, new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("验证码请求过于频繁"));
    }

    @Test
    void preHandleAllowsLoginRequestsWithinLimit() throws Exception {
        Fixture fixture = createFixture(1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/user/login"), response, new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations).increment(any(String.class));
        verify(fixture.stringRedisTemplate).expire(any(String.class), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    void preHandleBypassesWhitelistedIpRequests() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.getWhitelistIps().add("127.0.0.1");
        Fixture fixture = createFixture(properties, 9L);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockHttpServletRequest request = fixture.request("/user/login");
        request.setRemoteAddr("127.0.0.1");

        boolean allowed = fixture.interceptor.preHandle(request, response, new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations, never()).increment(any(String.class));
    }

    @Test
    void preHandleIgnoresSpoofedForwardedForHeader() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.getWhitelistIps().add("127.0.0.1");
        Fixture fixture = createFixture(properties, 6L);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockHttpServletRequest request = fixture.request("/user/code");
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "127.0.0.1");

        boolean allowed = fixture.interceptor.preHandle(request, response, new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
    }

    @Test
    void preHandleUsesConfiguredLoginLimitOverride() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        RateLimitProperties.Rule rule = new RateLimitProperties.Rule();
        rule.setLimit(1L);
        rule.setWindowSeconds(60L);
        properties.getRules().put("user:login", rule);
        Fixture fixture = createFixture(properties, 1L, 2L);

        MockHttpServletResponse firstResponse = new MockHttpServletResponse();
        MockHttpServletResponse secondResponse = new MockHttpServletResponse();

        boolean firstAllowed = fixture.interceptor.preHandle(fixture.request("/user/login"), firstResponse,
                new Object());
        boolean secondAllowed = fixture.interceptor.preHandle(fixture.request("/user/login"), secondResponse,
                new Object());

        assertTrue(firstAllowed);
        assertFalse(secondAllowed);
        assertEquals(429, secondResponse.getStatus());
    }

    @Test
    void preHandleRejectsBlogPublishRequestsAfterLimit() throws Exception {
        Fixture fixture = createFixture(7L);
        MockHttpServletResponse response = new MockHttpServletResponse();
        UserDTO user = new UserDTO();
        user.setId(18L);
        UserHolder.saveUser(user);

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/blog"), response, new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("发布内容过于频繁"));
    }

    @Test
    void preHandleRejectsBlogCommentRequestsAfterLimit() throws Exception {
        Fixture fixture = createFixture(13L);
        MockHttpServletResponse response = new MockHttpServletResponse();
        UserDTO user = new UserDTO();
        user.setId(19L);
        UserHolder.saveUser(user);

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/blog-comments"), response, new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("评论内容过于频繁"));
    }

    @Test
    void preHandleRejectsSeckillRequestsAfterIpLimit() throws Exception {
        Fixture fixture = createFixture(21L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/voucher-order/seckill/1"), response,
                new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("当前IP秒杀请求过于频繁"));
    }

    @Test
    void preHandleRejectsSeckillRequestsAfterUserLimit() throws Exception {
        Fixture fixture = createFixture(1L, 4L);
        MockHttpServletResponse response = new MockHttpServletResponse();
        UserDTO user = new UserDTO();
        user.setId(8L);
        UserHolder.saveUser(user);

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/voucher-order/seckill/1"), response,
                new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("当前账号秒杀请求过于频繁"));
    }

    @Test
    void preHandleAllowsSeckillRequestWithoutUserWhenIpWithinLimit() throws Exception {
        Fixture fixture = createFixture(1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/voucher-order/seckill/1"), response,
                new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations).increment(any(String.class));
    }

    @Test
    void preHandleIgnoresNonTargetPaths() throws Exception {
        Fixture fixture = createFixture(1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/shop/1"), response, new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations, never()).increment(any(String.class));
    }

    private Fixture createFixture(Long... counters) {
        return createFixture(new RateLimitProperties(), counters);
    }

    private Fixture createFixture(RateLimitProperties properties, Long... counters) {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        if (counters.length == 1) {
            when(valueOperations.increment(any(String.class))).thenReturn(counters[0]);
        } else {
            Long[] remaining = new Long[counters.length - 1];
            System.arraycopy(counters, 1, remaining, 0, remaining.length);
            when(valueOperations.increment(any(String.class))).thenReturn(counters[0], remaining);
        }
        return new Fixture(new LoginRateLimitInterceptor(stringRedisTemplate, properties), stringRedisTemplate,
                valueOperations);
    }

    private static class Fixture {
        private final LoginRateLimitInterceptor interceptor;
        private final StringRedisTemplate stringRedisTemplate;
        private final ValueOperations<String, String> valueOperations;

        private Fixture(LoginRateLimitInterceptor interceptor,
                StringRedisTemplate stringRedisTemplate,
                ValueOperations<String, String> valueOperations) {
            this.interceptor = interceptor;
            this.stringRedisTemplate = stringRedisTemplate;
            this.valueOperations = valueOperations;
        }

        private MockHttpServletRequest request(String uri) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI(uri);
            request.setRemoteAddr("10.0.0.1");
            return request;
        }
    }
}
