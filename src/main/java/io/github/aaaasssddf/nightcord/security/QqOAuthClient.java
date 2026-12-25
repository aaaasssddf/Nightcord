package io.github.aaaasssddf.nightcord.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2UserAuthority;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** QQ 互联的授权码交换和身份查询，成功后交回 Spring Security 处理登录。 */
@Component
public final class QqOAuthClient implements OAuthClientAdapter {
    public static final String REGISTRATION_ID = "qq";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration TIMEOUT = Duration.ofSeconds(8);

    // 首次发起 QQ 请求时再创建客户端。GET 参数包含凭证，禁止跟随重定向，也不记录请求地址。
    private static class ClientHolder {
        private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public String registrationId() {
        return REGISTRATION_ID;
    }

    @Override
    public void validate(ClientRegistration client) {
        if (missing(client.getClientId()) || missing(client.getClientSecret())) {
            throw new IllegalArgumentException("启用 qq 配置前请设置 QQ_APP_ID 和 QQ_APP_KEY");
        }
    }

    private static boolean missing(String value) {
        return value == null || value.isBlank() || value.startsWith("${");
    }

    @Override
    public boolean usePkce() {
        // QQ 互联未公布 PKCE 参数，仍由 Spring Security 校验授权请求的 state。
        return false;
    }

    @Override
    public OAuth2AccessTokenResponse exchange(OAuth2AuthorizationCodeGrantRequest grant) {
        var client = grant.getClientRegistration();
        var exchange = grant.getAuthorizationExchange();
        URI endpoint = UriComponentsBuilder.fromUriString(client.getProviderDetails().getTokenUri())
                .queryParam("grant_type", "authorization_code")
                .queryParam("client_id", "{appId}").queryParam("client_secret", "{key}")
                .queryParam("code", "{code}").queryParam("redirect_uri", "{redirect}")
                .queryParam("fmt", "json").encode()
                .buildAndExpand(client.getClientId(), client.getClientSecret(),
                        exchange.getAuthorizationResponse().getCode(),
                        exchange.getAuthorizationRequest().getRedirectUri()).toUri();
        var token = get(endpoint);
        String accessToken = requiredText(token, "access_token");
        long seconds = token.path("expires_in").asLong(0);
        if (seconds <= 0 || seconds > Integer.MAX_VALUE) throw invalidResponse();
        return OAuth2AccessTokenResponse.withToken(accessToken).tokenType(OAuth2AccessToken.TokenType.BEARER)
                .scopes(client.getScopes()).expiresIn(seconds).build();
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) {
        var client = request.getClientRegistration();
        String appId = client.getClientId();
        String token = request.getAccessToken().getTokenValue();
        var provider = client.getProviderDetails();
        var me = get(UriComponentsBuilder.fromUri(URI.create(provider.getTokenUri()).resolve("me"))
                .queryParam("access_token", "{token}").queryParam("fmt", "json")
                .encode().buildAndExpand(token).toUri());
        if (!appId.equals(me.path("client_id").asText())) throw invalidResponse();
        String openId = requiredText(me, "openid");
        // OpenID 只在同一个 QQ 应用内唯一。更换应用不能让用户认领旧身份。
        String subject = appId + ":" + openId;
        if (subject.length() > 255 || openId.chars().anyMatch(Character::isISOControl)) throw invalidResponse();

        var info = get(UriComponentsBuilder.fromUriString(provider.getUserInfoEndpoint().getUri())
                .queryParam("access_token", "{token}").queryParam("oauth_consumer_key", "{appId}")
                .queryParam("openid", "{openId}").queryParam("format", "json")
                .encode().buildAndExpand(token, appId, openId).toUri());
        if (!"0".equals(info.path("ret").asText())) throw invalidResponse();
        // 头像地址仅用于服务端同步，不写入公开资料。并非所有用户都提供大图。
        Map<String, Object> attributes = Map.of("id", subject, "nickname", info.path("nickname").asText(""),
                "figureurl_qq_2", info.path("figureurl_qq_2").asText(""),
                "figureurl_qq_1", info.path("figureurl_qq_1").asText(""));
        return new DefaultOAuth2User(List.of(new OAuth2UserAuthority(attributes)), attributes, "id");
    }

    private JsonNode get(URI uri) {
        var request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("Accept", "application/json").GET().build();
        try {
            var response = ClientHolder.HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) throw invalidResponse();
            var body = JSON.readTree(response.body());
            if (body == null || !body.isObject() || body.has("error")) throw invalidResponse();
            return body;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw invalidResponse();
        } catch (IOException failure) {
            // 上游异常可能携带完整请求参数或含令牌的响应体。
            throw invalidResponse();
        }
    }

    private static String requiredText(JsonNode object, String field) {
        var value = object.path(field);
        if (!value.isTextual() || value.textValue().isBlank()) throw invalidResponse();
        return value.textValue();
    }

    private static OAuth2AuthenticationException invalidResponse() {
        return new OAuth2AuthenticationException("invalid_qq_response");
    }
}
