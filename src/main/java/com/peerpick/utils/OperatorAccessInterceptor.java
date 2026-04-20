package com.peerpick.utils;

import cn.hutool.json.JSONUtil;
import com.peerpick.config.OperatorAccessProperties;
import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

@Slf4j
public class OperatorAccessInterceptor implements HandlerInterceptor {

    private final OperatorAccessProperties operatorAccessProperties;

    public OperatorAccessInterceptor(OperatorAccessProperties operatorAccessProperties) {
        this.operatorAccessProperties = operatorAccessProperties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        UserDTO user = UserHolder.getUser();
        if (user == null) {
            renderUnauthorized(response, "请先登录");
            return false;
        }
        if (!operatorAccessProperties.isAllowed(user.getId())) {
            log.warn("operator access denied, uri={}, userId={}", request.getRequestURI(), user.getId());
            renderForbidden(response, "无权限");
            return false;
        }
        return true;
    }

    private void renderUnauthorized(HttpServletResponse response, String reason) throws IOException {
        response.setStatus(401);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(Result.fail(reason)));
    }

    private void renderForbidden(HttpServletResponse response, String reason) throws IOException {
        response.setStatus(403);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(Result.fail(reason)));
    }
}
