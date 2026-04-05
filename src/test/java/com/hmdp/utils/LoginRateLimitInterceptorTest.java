package com.hmdp.utils;

import com.hmdp.dto.UserDTO;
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
import static org.mockito.ArgumentMatchers.anyString;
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
        verify(fixture.valueOperations).increment(anyString());
        verify(fixture.stringRedisTemplate).expire(anyString(), eq(60L), eq(TimeUnit.SECONDS));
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
        verify(fixture.valueOperations).increment(anyString());
        verify(fixture.stringRedisTemplate).expire(anyString(), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    void preHandleRejectsSeckillRequestsAfterIpLimit() throws Exception {
        Fixture fixture = createFixture(21L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/voucher-order/seckill/1"), response, new Object());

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

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/voucher-order/seckill/1"), response, new Object());

        assertFalse(allowed);
        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("当前账号秒杀请求过于频繁"));
    }

    @Test
    void preHandleAllowsSeckillRequestWithoutUserWhenIpWithinLimit() throws Exception {
        Fixture fixture = createFixture(1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/voucher-order/seckill/1"), response, new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations).increment(anyString());
    }

    @Test
    void preHandleIgnoresNonTargetPaths() throws Exception {
        Fixture fixture = createFixture(1L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = fixture.interceptor.preHandle(fixture.request("/shop/1"), response, new Object());

        assertTrue(allowed);
        verify(fixture.valueOperations, never()).increment(anyString());
    }

    private Fixture createFixture(Long... counters) {
        StringRedisTemplate stringRedisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        if (counters.length == 1) {
            when(valueOperations.increment(anyString())).thenReturn(counters[0]);
        } else {
            Long[] remaining = new Long[counters.length - 1];
            System.arraycopy(counters, 1, remaining, 0, remaining.length);
            when(valueOperations.increment(anyString())).thenReturn(counters[0], remaining);
        }
        return new Fixture(new LoginRateLimitInterceptor(stringRedisTemplate), stringRedisTemplate, valueOperations);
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
            request.setRemoteAddr("127.0.0.1");
            return request;
        }
    }
}
