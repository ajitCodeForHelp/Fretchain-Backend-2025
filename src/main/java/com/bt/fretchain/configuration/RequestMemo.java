package com.bt.fretchain.configuration;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.function.Supplier;

/**
 * Remembers a value for the length of ONE web request, so small settings tables that are read several times while
 * a request is handled (pricing, service areas...) hit the database once. Nothing outlives the request, so there is
 * no stale data and nothing to clear. Outside a web request (schedulers, tests) it simply loads every time.
 */
public final class RequestMemo {
    private RequestMemo() { }

    @SuppressWarnings("unchecked")
    public static <T> T get(String key, Supplier<T> load) {
        RequestAttributes req = RequestContextHolder.getRequestAttributes();
        if (req == null) {
            return load.get();
        }
        String k = "fc.memo." + key;
        Object hit = req.getAttribute(k, RequestAttributes.SCOPE_REQUEST);
        if (hit != null) {
            return (T) hit;
        }
        T value = load.get();
        if (value != null) {
            req.setAttribute(k, value, RequestAttributes.SCOPE_REQUEST);
        }
        return value;
    }
}
