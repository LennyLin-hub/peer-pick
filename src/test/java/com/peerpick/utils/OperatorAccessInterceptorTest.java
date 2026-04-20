package com.peerpick.utils;

import com.peerpick.config.OperatorAccessProperties;
import com.peerpick.dto.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OperatorAccessInterceptorTest {

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void preHandleAllowsConfiguredOperatorUser() throws Exception {
        OperatorAccessProperties properties = new OperatorAccessProperties();
        properties.getUserIds().add(1L);
        OperatorAccessInterceptor interceptor = new OperatorAccessInterceptor(properties);
        UserDTO user = new UserDTO();
        user.setId(1L);
        UserHolder.saveUser(user);

        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(new MockHttpServletRequest("GET", "/voucher-order/retry-ledger/summary"), response, new Object());

        assertTrue(allowed);
        assertEquals(200, response.getStatus());
    }

    @Test
    void preHandleRejectsNonOperatorUser() throws Exception {
        OperatorAccessProperties properties = new OperatorAccessProperties();
        properties.getUserIds().add(1L);
        OperatorAccessInterceptor interceptor = new OperatorAccessInterceptor(properties);
        UserDTO user = new UserDTO();
        user.setId(2L);
        UserHolder.saveUser(user);

        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(new MockHttpServletRequest("GET", "/voucher-order/retry-ledger/summary"), response, new Object());

        assertFalse(allowed);
        assertEquals(403, response.getStatus());
    }
}
