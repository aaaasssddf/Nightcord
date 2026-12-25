package io.github.aaaasssddf.nightcord.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.security.oauth2.client.registration.demo.client-id=demo",
        "spring.security.oauth2.client.registration.demo.client-secret=fake-value",
        "spring.security.oauth2.client.registration.demo.authorization-grant-type=authorization_code",
        "spring.security.oauth2.client.registration.demo.redirect-uri={baseUrl}/login/oauth2/code/{registrationId}",
        "spring.security.oauth2.client.provider.demo.authorization-uri=https://demo.example/auth",
        "spring.security.oauth2.client.provider.demo.token-uri=https://demo.example/token",
        "spring.security.oauth2.client.provider.demo.user-info-uri=https://demo.example/profile",
        "spring.security.oauth2.client.provider.demo.user-name-attribute=id"
})
@Import(LoginPlatformsTest.DemoPlatform.class)
@AutoConfigureMockMvc
class LoginPlatformsTest {
    @Autowired LoginPlatforms platforms;
    @Autowired AuthService auth;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    static class DemoPlatform implements LoginPlatformAdapter {
        @Override public AuthBadge badge() { return new AuthBadge("demo", "Demo ID"); }
        @Override public String loginIcon() { return "oauth2.svg"; }
        @Override public List<String> avatarFields() { return List.of("photo"); }
        @Override public URI trustedAvatar(URI uri) {
            return "images.example".equals(uri.getHost()) ? uri : null;
        }
    }

    @Test
    void onePlatformBeanProvidesBothLoginButtons() throws Exception {
        mvc.perform(get("/api/v2/conf/auth/providers").header("Origin", "https://blog.example"))
                .andExpect(jsonPath("$.providers[0].label").value("Demo ID"))
                .andExpect(jsonPath("$.providers[0].icon").value("http://localhost/artalk/icons/oauth2.svg"));
        mvc.perform(get("/ui/login").param("origin", "https://blog.example"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Demo ID")))
                .andExpect(content().string(containsString("/artalk/icons/oauth2.svg")));
        var fallback = platforms.button(new LoginProviders.Option("unlisted", "Other", "OIDC", "/login"));
        assertThat(fallback.name()).isEqualTo("Other");
        assertThat(fallback.icon()).endsWith("/oidc.svg");
    }

    @Test
    @Transactional
    void sameBadgeSurvivesLoginAndModerationWithoutExposingIssuer() throws Exception {
        var principal = new DefaultOAuth2User(List.of(), Map.of("id", "external-demo-id"), "id");
        var session = auth.login(new OAuth2AuthenticationToken(principal, List.of(), "demo"));
        String header = "Bearer " + session.token();
        mvc.perform(get("/api/v2/user/status").header("Authorization", header))
                .andExpect(jsonPath("$.auth_provider").value("demo"))
                .andExpect(jsonPath("$.auth_provider_name").value("Demo ID"));
        mvc.perform(post("/api/v2/comments").header("Authorization", header).contentType("application/json")
                        .content("{\"page_key\":\"platforms\",\"content\":\"hello\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.auth_provider").value("demo"));
        var admin = user("admin").roles("ADMIN");
        var data = mvc.perform(get("/api/admin/comments").with(admin)).andReturn().getResponse().getContentAsByteArray();
        String id = json.readTree(data).get(0).get("id").asText();
        mvc.perform(patch("/api/admin/comments/{id}/approve", id).with(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v2/comments").param("page_key", "platforms"))
                .andExpect(jsonPath("$.comments[0].auth_provider").value("demo"))
                .andExpect(jsonPath("$.comments[0].auth_provider_name").value("Demo ID"))
                .andExpect(content().string(not(containsString("oauth2:demo"))))
                .andExpect(content().string(not(containsString("external-demo-id"))));
    }

    @Test
    void rejectsConflictsAndUntrustedImageSources() {
        var badge = platforms.badgeForIssuer("oauth2:demo");
        assertThat(platforms.avatarSources(badge, Map.of("photo", "https://images.example/me")))
                .containsExactly(URI.create("https://images.example/me"));
        for (String url : List.of("https://evil.example/me", "https://name@images.example/me",
                "http://images.example/me", "https://images.example:8080/me", "file:///photo")) {
            assertThat(platforms.avatarSources(badge, Map.of("photo", url))).isEmpty();
        }
        assertThatThrownBy(() -> new LoginPlatforms(List.of(new DemoPlatform(), new DemoPlatform())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginPlatforms(List.of(() -> AuthBadge.GUEST)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthBadge("../demo", "Demo")).isInstanceOf(IllegalArgumentException.class);
    }
}
