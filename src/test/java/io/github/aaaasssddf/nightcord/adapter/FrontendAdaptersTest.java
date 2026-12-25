package io.github.aaaasssddf.nightcord.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.controller.FrontendProtocol;
import io.github.aaaasssddf.nightcord.service.SessionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import({FrontendAdaptersTest.SampleAdapter.class, FrontendAdaptersTest.SampleController.class})
class FrontendAdaptersTest {
    @Autowired MockMvc mvc;
    @Autowired FrontendAdapters adapters;
    @Autowired ObjectMapper json;

    // 仅测试上下文注册这个协议，验证新增前端不需要改动安全配置或公共过滤器。
    static class SampleAdapter implements FrontendAdapter {
        @Override public String id() { return "sample"; }
        @Override public List<String> publicReads() { return List.of("/api/sample"); }
        @Override public List<String> publicWrites() { return List.of("/sample/*/posts"); }
        @Override public List<String> csrfExemptions() { return publicWrites(); }
        @Override public List<String> extraHeaders() { return List.of("X-Sample-Client"); }
        @Override public List<String> accountWrites() { return List.of("/api/sample"); }
        @Override public String expiredSession(boolean read) { return "{\"expired\":true}"; }

        @Override
        public ResponseEntity<?> invalidRequest(String message) {
            return ResponseEntity.unprocessableEntity().body(Map.of("reason", message));
        }

        @Override
        public String loginCallback(SessionService.Login login, String origin, ObjectMapper json) {
            return "window.opener.postMessage('sample', '%s');".formatted(origin);
        }
    }

    @TestComponent
    @RestController
    @FrontendProtocol
    static class SampleController {
        @GetMapping("/api/sample")
        int read(@RequestParam int page) { return page; }

        @PostMapping("/api/sample")
        String account() { return "ok"; }

        @PostMapping("/sample/{site}/posts")
        Map<String, String> post(@RequestBody Map<String, String> body) { return body; }
    }

    @Test
    void routesAndErrorsComeFromTheNewBean() throws Exception {
        mvc.perform(options("/sample/demo/posts").header("Origin", "https://blog.example")
                        .header("Access-Control-Request-Headers", "X-Sample-Client")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://blog.example"));
        mvc.perform(post("/sample/demo/posts").contentType("application/json").content("{\"name\":\"ok\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("ok"));
        mvc.perform(post("/sample/demo/posts").contentType("application/json").content("{"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.reason").exists());
        mvc.perform(get("/api/sample")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").exists());
        mvc.perform(get("/api/sample?page=1")).andExpect(status().isOk());
        mvc.perform(head("/api/sample?page=1")).andExpect(status().isOk());
        mvc.perform(post("/api/sample")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(post("/sample/demo/posts").header("Authorization", "Bearer bad"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.expired").value(true));
    }

    @Test
    void publicHeadMatchesTheSameProtocolWithoutSkippingSessionChecks() {
        var artalk = new MockHttpServletRequest("HEAD", "/api/v2/conf");
        assertThat(adapters.ignoresBearer(artalk)).isFalse();
        assertThat(adapters.forRequest(artalk).expiredSession(false)).contains("\"can_retry\":false");
        var waline = new MockHttpServletRequest("HEAD", "/waline/demo/api/comment");
        assertThat(adapters.forRequest(waline).expiredSession(false)).contains("\"errno\":401");
    }

    @Test
    @WithMockUser(authorities = "ACCOUNT")
    void accountCanUseProtectedPost() throws Exception {
        mvc.perform(post("/api/sample")).andExpect(status().isOk()).andExpect(content().string("ok"));
    }

    @Test
    void callbackUsesRegisteredClientAndFallsBackToNative() throws Exception {
        var login = new SessionService.Login("sample-token", 123L, null);
        String origin = "https://blog.example";
        assertThat(adapters.client("sample").loginCallback(login, origin, json)).contains("sample", origin);
        assertThat(adapters.client("other").loginCallback(login, origin, json)).contains("nightcord:login");
        assertThat(adapters.client(null)).isSameAs(FrontendAdapters.NATIVE);
    }

    @Test
    void refusesReservedIdsAndConflictingSecurityRules() {
        var sample = new SampleAdapter();
        assertThatThrownBy(() -> new FrontendAdapters(List.of(() -> "native")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("native");
        assertThatThrownBy(() -> new FrontendAdapters(List.of(sample, sample)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("sample");
        var conflict = new FrontendAdapter() {
            @Override public String id() { return "other"; }
            @Override public List<String> accountReads() { return List.of("/api/sample"); }
        };
        assertThatThrownBy(() -> new FrontendAdapters(List.of(sample, conflict)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("GET /api/sample");
        for (String path : List.of("/api/admin/comments", "/api/auth/me", "/admin/**", "/api/**")) {
            var reserved = new FrontendAdapter() {
                @Override public String id() { return "reserved"; }
                @Override public List<String> publicReads() { return List.of(path); }
            };
            assertThatThrownBy(() -> new FrontendAdapters(List.of(reserved)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(path);
        }
    }
}
