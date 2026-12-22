package com.pickip.auth;

import com.jayway.jsonpath.JsonPath;
import com.pickip.TestcontainersConfiguration;
import com.pickip.auth.oauth.SocialProfile;
import com.pickip.auth.oauth.kakao.KakaoOAuthClient;
import com.pickip.auth.service.AuthService;
import com.pickip.auth.domain.SocialProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AuthIntegrationTests {

    private static final String APP_REDIRECT_URI = "pickip://auth/callback";
    private static final String WEB_REDIRECT_URI = "http://localhost:5173/auth/callback";
    private static final String WEB_ORIGIN = "http://localhost:5173";
    private static final String CODE_VERIFIER = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    AuthService authService;

    @MockitoSpyBean
    KakaoOAuthClient kakaoOAuthClient;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("DELETE FROM social_login_attempts");
        jdbcTemplate.update("DELETE FROM refresh_tokens");
        jdbcTemplate.update("DELETE FROM social_accounts");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void kakaoLoginIssuesAndRotatesPickipTokens() throws Exception {
        doReturn(new SocialProfile("123456789", "pickip@example.com", "피킵", "https://example.com/profile.png"))
                .when(kakaoOAuthClient).fetchProfile("authorization-code");

        String codeChallenge = pkceChallenge(CODE_VERIFIER);
        MvcResult authorizeResult = mockMvc.perform(get("/api/v1/auth/oauth/kakao/authorize")
                        .param("appRedirectUri", APP_REDIRECT_URI)
                        .param("codeChallenge", codeChallenge))
                .andExpect(status().isFound())
                .andReturn();

        String kakaoLocation = authorizeResult.getResponse().getHeader("Location");
        assertThat(kakaoLocation).startsWith("https://kauth.kakao.com/oauth/authorize");
        String state = queryParameter(kakaoLocation, "state");

        MvcResult callbackResult = mockMvc.perform(get("/api/v1/auth/oauth/kakao/callback")
                        .param("code", "authorization-code")
                        .param("state", state))
                .andExpect(status().isFound())
                .andReturn();

        String appLocation = callbackResult.getResponse().getHeader("Location");
        assertThat(appLocation).startsWith(APP_REDIRECT_URI + "?code=");
        assertThat(appLocation).doesNotContain("accessToken", "refreshToken");
        assertThat(queryParameter(appLocation, "codeChallenge")).isEqualTo(codeChallenge);
        String exchangeCode = queryParameter(appLocation, "code");

        MvcResult exchangeResult = mockMvc.perform(post("/api/v1/auth/oauth/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "codeVerifier": "%s",
                                  "deviceId": "ios-test-device"
                                }
                                """.formatted(exchangeCode, CODE_VERIFIER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();

        String exchangeBody = exchangeResult.getResponse().getContentAsString();
        String accessToken = JsonPath.read(exchangeBody, "$.accessToken");
        String firstRefreshToken = JsonPath.read(exchangeBody, "$.refreshToken");

        mockMvc.perform(post("/api/v1/auth/oauth/exchange")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "codeVerifier": "%s"
                                }
                                """.formatted(exchangeCode, CODE_VERIFIER)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_EXCHANGE_CODE"));

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("pickip@example.com"))
                .andExpect(jsonPath("$.displayName").value("피킵"));

        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(firstRefreshToken)))
                .andExpect(status().isOk())
                .andReturn();
        String rotatedRefreshToken = JsonPath.read(refreshResult.getResponse().getContentAsString(), "$.refreshToken");
        assertThat(rotatedRefreshToken).isNotEqualTo(firstRefreshToken);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(firstRefreshToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(rotatedRefreshToken)))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(rotatedRefreshToken)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authorizeRejectsUnregisteredAppRedirectUri() throws Exception {
        mockMvc.perform(get("/api/v1/auth/oauth/kakao/authorize")
                        .param("appRedirectUri", "https://attacker.example/callback")
                        .param("codeChallenge", pkceChallenge(CODE_VERIFIER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_REDIRECT_URI"));
    }

    @Test
    void firstWebLoginReturnsChallengeForTheMatchingVerifierWithoutOptionalProfile() throws Exception {
        doReturn(new SocialProfile("new-kakao-user", null, null, null))
                .when(kakaoOAuthClient).fetchProfile("new-user-code");
        String challenge = pkceChallenge(CODE_VERIFIER);
        MvcResult authorize = mockMvc.perform(get("/api/v1/auth/oauth/kakao/authorize")
                        .param("appRedirectUri", WEB_REDIRECT_URI)
                        .param("codeChallenge", challenge))
                .andExpect(status().isFound()).andReturn();
        String state = queryParameter(authorize.getResponse().getHeader("Location"), "state");
        MvcResult callback = mockMvc.perform(get("/api/v1/auth/oauth/kakao/callback")
                        .param("code", "new-user-code").param("state", state))
                .andExpect(status().isFound()).andReturn();
        String location = callback.getResponse().getHeader("Location");
        assertThat(location).startsWith(WEB_REDIRECT_URI + "?code=");
        assertThat(queryParameter(location, "codeChallenge")).isEqualTo(challenge);
        assertThat(location).doesNotContain(CODE_VERIFIER, "accessToken", "refreshToken");
        String code = queryParameter(location, "code");

        mockMvc.perform(post("/api/v1/auth/web/exchange")
                        .header("Origin", WEB_ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\",\"codeVerifier\":\"%s\"}".formatted(code, "x".repeat(43))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_EXCHANGE_CODE"));
        MvcResult exchange = mockMvc.perform(post("/api/v1/auth/web/exchange")
                        .header("Origin", WEB_ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\",\"codeVerifier\":\"%s\"}".formatted(code, CODE_VERIFIER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").doesNotExist()).andReturn();
        String accessToken = JsonPath.read(exchange.getResponse().getContentAsString(), "$.accessToken");
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test
    void webLoginKeepsRefreshTokenInHttpOnlyCookieAndRotatesIt() throws Exception {
        doReturn(new SocialProfile("web-user", "web@example.com", "웹 사용자", null))
                .when(kakaoOAuthClient).fetchProfile("web-authorization-code");
        String challenge = pkceChallenge(CODE_VERIFIER);
        String state = queryParameter(authService.beginSocialLogin(SocialProvider.KAKAO,
                WEB_REDIRECT_URI, challenge).toString(), "state");
        String redirect = authService.completeSocialLogin(SocialProvider.KAKAO,
                "web-authorization-code", state).toString();
        assertThat(redirect).startsWith(WEB_REDIRECT_URI + "?code=");

        String exchangeCode = queryParameter(redirect, "code");
        String exchangeBody = """
                {"code":"%s","codeVerifier":"%s"}
                """.formatted(exchangeCode, CODE_VERIFIER);
        mockMvc.perform(post("/api/v1/auth/web/exchange")
                        .contentType(MediaType.APPLICATION_JSON).content(exchangeBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_WEB_ORIGIN"));

        MvcResult exchange = mockMvc.perform(post("/api/v1/auth/web/exchange")
                        .header("Origin", WEB_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content(exchangeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();
        String firstCookie = exchange.getResponse().getHeader("Set-Cookie");
        assertThat(firstCookie).contains("HttpOnly", "SameSite=Strict", "Path=/api/v1/auth/web");
        assertThat(exchange.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");

        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/web/refresh")
                        .header("Origin", WEB_ORIGIN).cookie(refreshCookie(firstCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();
        String secondCookie = refreshed.getResponse().getHeader("Set-Cookie");
        assertThat(secondCookie).isNotEqualTo(firstCookie);

        mockMvc.perform(post("/api/v1/auth/web/refresh")
                        .header("Origin", WEB_ORIGIN).cookie(refreshCookie(firstCookie)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        mockMvc.perform(post("/api/v1/auth/web/logout")
                        .header("Origin", WEB_ORIGIN).cookie(refreshCookie(secondCookie)))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/web/refresh")
                        .header("Origin", WEB_ORIGIN).cookie(refreshCookie(secondCookie)))
                .andExpect(status().isUnauthorized());
    }

    private Cookie refreshCookie(String setCookie) {
        String value = setCookie.substring("pickip_refresh=".length(), setCookie.indexOf(';'));
        return new Cookie("pickip_refresh", value);
    }

    @Test
    void providerCallRunsWithoutDatabaseTransaction() throws Exception {
        AtomicBoolean duringTransaction = new AtomicBoolean(true);
        doAnswer(invocation -> {
            duringTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new SocialProfile("profile-1", null, "User", null);
        }).when(kakaoOAuthClient).fetchProfile("no-lock-code");
        String state = queryParameter(authService.beginSocialLogin(SocialProvider.KAKAO,
                APP_REDIRECT_URI, pkceChallenge(CODE_VERIFIER)).toString(), "state");

        authService.completeSocialLogin(SocialProvider.KAKAO, "no-lock-code", state);

        assertThat(duringTransaction).isFalse();
    }

    @Test
    void simultaneousFirstLoginsShareOneSocialAccount() throws Exception {
        SocialProfile profile = new SocialProfile("same-kakao-id", null, "User", null);
        doReturn(profile).when(kakaoOAuthClient).fetchProfile("first-code");
        doReturn(profile).when(kakaoOAuthClient).fetchProfile("second-code");
        String firstState = queryParameter(authService.beginSocialLogin(SocialProvider.KAKAO,
                APP_REDIRECT_URI, pkceChallenge(CODE_VERIFIER)).toString(), "state");
        String secondState = queryParameter(authService.beginSocialLogin(SocialProvider.KAKAO,
                APP_REDIRECT_URI, pkceChallenge(CODE_VERIFIER)).toString(), "state");
        CountDownLatch start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                start.await();
                return authService.completeSocialLogin(SocialProvider.KAKAO, "first-code", firstState);
            });
            var second = workers.submit(() -> {
                start.await();
                return authService.completeSocialLogin(SocialProvider.KAKAO, "second-code", secondState);
            });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM social_accounts", Integer.class)).isEqualTo(1);
    }

    @Test
    void authTablesUseBigintIdentityAndHaveNoForeignKeys() {
        List<String> tables = List.of("users", "social_accounts", "refresh_tokens", "social_login_attempts");
        for (String table : tables) {
            Integer identityColumnCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM information_schema.columns
                    WHERE table_schema = 'public'
                      AND table_name = ?
                      AND column_name = 'id'
                      AND data_type = 'bigint'
                      AND is_identity = 'YES'
                    """, Integer.class, table);
            assertThat(identityColumnCount).as(table + " BIGINT identity PK").isEqualTo(1);
        }

        Integer foreignKeyCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.table_constraints
                WHERE table_schema = 'public'
                  AND constraint_type = 'FOREIGN KEY'
                """, Integer.class);
        assertThat(foreignKeyCount).isZero();

        int inserted = jdbcTemplate.update("""
                INSERT INTO refresh_tokens (user_id, token_hash, expires_at, created_at)
                VALUES (999999999, repeat('a', 64), CURRENT_TIMESTAMP + INTERVAL '1 day', CURRENT_TIMESTAMP)
                """);
        assertThat(inserted).isEqualTo(1);
    }

    private String queryParameter(String uri, String name) {
        return UriComponentsBuilder.fromUriString(uri).build().getQueryParams().getFirst(name);
    }

    private String pkceChallenge(String verifier) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
}
