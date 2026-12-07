package com.bt.fretchain.configuration;

import com.bt.fretchain.primary.serviceImpl.PlatformInfoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * While the admin has Maintenance mode on (Settings → Platform), the customer and driver apps get statusCode 503 with the admin's
 * message. The admin and partner panels keep working, and the apps can still read /home/platform to show the message.
 */
@Component
@RequiredArgsConstructor
public class MaintenanceInterceptor implements HandlerInterceptor {

    private final PlatformInfoService platform;

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        String path = req.getRequestURI();
        if (!platform.maintenance() || path.startsWith("/customer/api/home/platform") || path.startsWith("/customer/api/home/contact")) return true;
        String msg = platform.current().getMaintenanceMessage();
        if (msg == null || msg.isBlank()) msg = "We are doing some maintenance. Please try again in a little while.";
        res.setStatus(200);
        res.setContentType("application/json");
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.getWriter().write("{\"statusCode\":503,\"message\":" + com.fasterxml.jackson.databind.node.TextNode.valueOf(msg) + ",\"data\":{\"maintenance\":true}}");
        return false;
    }
}
