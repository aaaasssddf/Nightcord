package com.nightcord.security;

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
        "GOOGLE_CLIENT_ID=google-test", "GOOGLE_CLIENT_SECRET=not-a-real-secret"
})
@ActiveProfiles({"test", "github", "google"})
@AutoConfigureMockMvc
class LoginProfilesTest {
    @Autowired MockMvc mvc;
    @Autowired ClientRegistrationRepository clients;

    @Test
    void presetClientsUseStableIdentifiersAndTheExpectedCallbacks() throws Exception {
        mvc.perform(get("/api/auth/providers")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("github")).andExpect(jsonPath("$[0].protocol").value("OAuth2"))
                .andExpect(jsonPath("$[1].id").value("google")).andExpect(jsonPath("$[1].protocol").value("OIDC"));
        assertThat(clients.findByRegistrationId("github").getProviderDetails().getUserInfoEndpoint()
                .getUserNameAttributeName()).isEqualTo("id");
        checkRedirect("github", "github.com");
        checkRedirect("google", "accounts.google.com");
    }

    private void checkRedirect(String id, String host) throws Exception {
        String url = mvc.perform(get("/oauth2/authorization/{id}", id).param("origin", "https://blog.example"))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        var redirect = UriComponentsBuilder.fromUriString(url).build();
        assertThat(redirect.getHost()).isEqualTo(host);
        String callback = redirect.getQueryParams().getFirst("redirect_uri");
        assertThat(URLDecoder.decode(callback, StandardCharsets.UTF_8))
                .isEqualTo("http://localhost/login/oauth2/code/" + id);
    }
}
