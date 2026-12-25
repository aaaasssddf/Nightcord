package io.github.aaaasssddf.nightcord.filter;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

/** 按请求来源地址限制发起第三方登录的次数。 */
class AuthRateLimit {
    private final Map<String, Integer> attempts = new HashMap<>();
    private final int limit;
    private long minute;

    AuthRateLimit(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Invalid auth rate limit");
        this.limit = limit;
    }

    synchronized void check(String address) {
        long now = System.currentTimeMillis() / 60_000;
        if (minute != now) {
            minute = now;
            attempts.clear();
        }
        int used = attempts.getOrDefault(address, 0);
        if (used >= limit || (used == 0 && attempts.size() >= 10_000)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts, retry in a minute");
        }
        attempts.put(address, used + 1);
    }
}
