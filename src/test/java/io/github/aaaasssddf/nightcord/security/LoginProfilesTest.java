package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.adapter.LoginPlatforms;
import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "GITHUB_CLIENT_ID=github-test", "GITHUB_CLIENT_SECRET=not-a-real-secret",
        "GOOGLE_CLIENT_ID=google-test", "GOOGLE_CLIENT_SECRET=not-a-real-secret",
        "QQ_APP_ID=123456", "QQ_APP_KEY=not-a-real-key"
})
@ActiveProfiles({"test", "github", "google", "qq"})
@AutoConfigureMockMvc
class LoginProfilesTest {
    @Autowired MockMvc mvc;
    @Autowired LoginPlatforms platforms;
    @Autowired ClientRegistrationRepository clients;

    @Test
    void distinguishesPlatformsAndServesTheirIconsToTheBlog() throws Exception {
        assertThat(platforms.badgeForIssuer("https://accounts.google.com")).isEqualTo(AuthBadge.GOOGLE);
        assertThat(platforms.badgeForIssuer("https://accounts.google.com.example")).isEqualTo(AuthBadge.OIDC);
        assertThat(platforms.badgeForIssuer("oauth2:github-other")).isEqualTo(AuthBadge.OAUTH2);
        assertThat(platforms.badgeForIssuer("oauth2:qq")).isEqualTo(AuthBadge.QQ);
        assertThat(platforms.badgeForIssuer("oauth2:qq-other")).isEqualTo(AuthBadge.OAUTH2);
        assertThat(platforms.badgeForIssuer(null)).isEqualTo(AuthBadge.UNKNOWN);
        mvc.perform(get("/api/v2/conf/auth/providers").header("Origin", "https://blog.example"))
                .andExpect(jsonPath("$.providers[0].icon").value("http://localhost/artalk/icons/github.svg"))
                .andExpect(jsonPath("$.providers[1].icon").value("http://localhost/artalk/icons/google.svg"))
                .andExpect(jsonPath("$.providers[2].icon").value("http://localhost/artalk/icons/qq-login.png"));
        for (var badge : java.util.List.of(AuthBadge.GITHUB, AuthBadge.GOOGLE, AuthBadge.QQ,
                AuthBadge.OIDC, AuthBadge.OAUTH2, AuthBadge.GUEST)) {
            mvc.perform(get("/artalk/icons/{name}.svg", badge.code()).header("Origin", "https://blog.example"))
                    .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("image/svg+xml"))
                    .andExpect(header().string("Access-Control-Allow-Origin", "https://blog.example"));
        }
    }

    @Test
    void presetClientsUseStableIdentifiersAndTheExpectedCallbacks() throws Exception {
        mvc.perform(get("/api/auth/providers")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("github")).andExpect(jsonPath("$[0].protocol").value("OAuth2"))
                .andExpect(jsonPath("$[1].id").value("google")).andExpect(jsonPath("$[1].protocol").value("OIDC"))
                .andExpect(jsonPath("$[2].id").value("qq")).andExpect(jsonPath("$[2].protocol").value("OAuth2"));
        assertThat(clients.findByRegistrationId("github").getProviderDetails().getUserInfoEndpoint()
                .getUserNameAttributeName()).isEqualTo("id");
        checkRedirect("github", "github.com");
        checkRedirect("google", "accounts.google.com");
        checkRedirect("qq", "graph.qq.com");
    }

    private void checkRedirect(String id, String host) throws Exception {
        String url = mvc.perform(get("/oauth2/authorization/{id}", id).param("origin", "https://blog.example"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        var redirect = UriComponentsBuilder.fromUriString(url).build();
        assertThat(redirect.getHost()).isEqualTo(host);
        assertThat(redirect.getQueryParams().getFirst("state")).isNotBlank();
        if ("qq".equals(id)) {
            assertThat(redirect.getPath()).isEqualTo("/oauth2.0/authorize");
            assertThat(redirect.getQueryParams().getFirst("scope")).isEqualTo("get_user_info");
            assertThat(url).doesNotContain("client_secret", "not-a-real-key");
        } else {
            assertThat(redirect.getQueryParams().getFirst("code_challenge_method")).isEqualTo("S256");
        }
        String callback = redirect.getQueryParams().getFirst("redirect_uri");
        assertThat(URLDecoder.decode(callback, StandardCharsets.UTF_8))
                .isEqualTo("http://localhost/login/oauth2/code/" + id);
    }
}
