package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@ActiveProfiles("test")
class AuthHttpTest {
    @Autowired TestRestTemplate http;
    @Autowired AuthService auth;

    @Test
    void servletErrorDispatchPreservesForbiddenStatusAndBrowserChallenge() {
        var html = new HttpHeaders();
        html.setAccept(List.of(MediaType.TEXT_HTML));
        var page = http.exchange("/admin/index.html", HttpMethod.GET, new HttpEntity<>(html), String.class);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(page.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Basic");

        var providers = http.getForEntity("/api/auth/providers", String.class);
        assertThat(providers.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(providers.getBody()).isEqualTo("[]");
        var principal = new DefaultOAuth2User(List.of(), Map.of("id", 26, "name", "Reader"), "id");
        var session = auth.login(new OAuth2AuthenticationToken(principal, List.of(), "github"));
        var headers = new HttpHeaders();
        headers.setBearerAuth(session.token());
        var profile = http.exchange("/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(profile.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(profile.getBody()).contains("Reader").doesNotContain(session.token());
        var users = http.exchange("/api/admin/users", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(users.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        var admin = http.withBasicAuth("test-admin", "test-only-not-for-deployment");
        assertThat(admin.getForEntity("/api/admin/users", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(http.getForEntity("/api/admin/users", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
