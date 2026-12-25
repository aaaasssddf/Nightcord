package io.github.aaaasssddf.nightcord.adapter;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 启动时汇总协议声明，访问规则、过滤器和异常处理器共用同一份路由。 */
@Component
public final class FrontendAdapters {
    public static final FrontendAdapter NATIVE = () -> "native";
    private static final Pattern RESERVED = Pattern.compile("^/(?:admin|api/admin|api/auth|oauth2|login/oauth2)(?:/|$)");

    private record Route(String path, boolean account, FrontendAdapter adapter,
                         RequestMatcher matcher) {}
    private record Challenge(RequestMatcher matcher, FrontendAdapter adapter) {}

    private final Map<String, FrontendAdapter> clients = new HashMap<>();
    private final Map<String, Route> routes = new LinkedHashMap<>();
    private final List<Challenge> challenges = new ArrayList<>();
    private final Set<String> configReads = new HashSet<>();
    private final List<String> exemptions = new ArrayList<>();
    private final List<String> headers;

    public FrontendAdapters(List<FrontendAdapter> adapters) {
        for (var adapter : adapters) {
            String id = adapter.id();
            if (id == null || id.isBlank() || NATIVE.id().equals(id) || clients.putIfAbsent(id, adapter) != null) {
                throw new IllegalArgumentException("无效或重复的前端标识 " + id);
            }
            register(HttpMethod.GET, adapter.publicReads(), false, adapter);
            register(HttpMethod.GET, adapter.publicResources(), false, NATIVE);
            register(HttpMethod.POST, adapter.publicWrites(), false, adapter);
            register(HttpMethod.GET, adapter.accountReads(), true, adapter);
            register(HttpMethod.POST, adapter.accountWrites(), true, adapter);
            for (String path : adapter.bearerChallenges()) {
                challenges.add(new Challenge(PathPatternRequestMatcher.withDefaults().matcher(path), adapter));
            }
            if (!adapter.publicReads().containsAll(adapter.anonymousConfigReads())) {
                throw new IllegalArgumentException("免令牌配置必须属于本协议的公开读路径 " + id);
            }
            configReads.addAll(adapter.anonymousConfigReads());
            for (String path : adapter.csrfExemptions()) {
                if (!adapter.publicWrites().contains(path) && !adapter.accountWrites().contains(path)) {
                    throw new IllegalArgumentException("CSRF 例外必须属于本协议的写路径 " + path);
                }
                exemptions.add(path);
            }
        }
        headers = adapters.stream().flatMap(a -> a.extraHeaders().stream()).distinct().toList();
    }

    private void register(HttpMethod method, List<String> paths, boolean account, FrontendAdapter adapter) {
        for (String path : paths) {
            // 防止误把管理、账号或授权流程直接注册为普通前端资源。安全链仍优先保护这些路径。
            if (RESERVED.matcher(path).find() || "/**".equals(path) || "/api/**".equals(path)) {
                throw new IllegalArgumentException("前端不能注册保留路径 " + path);
            }
            String key = method + " " + path;
            var builder = PathPatternRequestMatcher.withDefaults();
            RequestMatcher matcher = builder.matcher(method, path);
            if (!account && HttpMethod.GET.equals(method)) {
                matcher = new OrRequestMatcher(matcher, builder.matcher(HttpMethod.HEAD, path));
            }
            if (routes.putIfAbsent(key, new Route(path, account, adapter, matcher)) != null) {
                throw new IllegalArgumentException("重复的前端路由 " + key);
            }
        }
    }

    public List<String> paths() {
        return routes.values().stream().map(Route::path).distinct().toList();
    }

    public boolean requiresAccount(HttpServletRequest request) {
        return routes.values().stream().anyMatch(r -> r.account() && r.matcher().matches(request));
    }

    public boolean permitsGuest(HttpServletRequest request) {
        return routes.values().stream().anyMatch(r -> !r.account() && r.matcher().matches(request));
    }

    public String[] csrfExemptions() { return exemptions.toArray(String[]::new); }
    public List<String> extraHeaders() { return headers; }

    public boolean ignoresBearer(HttpServletRequest request) {
        return "GET".equals(request.getMethod())
                && configReads.contains(request.getRequestURI().substring(request.getContextPath().length()));
    }

    public boolean bearerChallenge(HttpServletRequest request) {
        return challenges.stream().anyMatch(r -> r.matcher().matches(request)) || requiresAccount(request);
    }

    public FrontendAdapter forRequest(HttpServletRequest request) {
        for (var route : routes.values()) if (route.matcher().matches(request)) return route.adapter();
        for (var route : challenges) if (route.matcher().matches(request)) return route.adapter();
        return NATIVE;
    }

    public FrontendAdapter client(String id) {
        return clients.getOrDefault(id, NATIVE);
    }
}
