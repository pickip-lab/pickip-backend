package com.pickip.auth.service;

import com.pickip.auth.config.AuthProperties;
import com.pickip.auth.domain.RefreshToken;
import com.pickip.auth.domain.SocialAccount;
import com.pickip.auth.domain.SocialLoginAttempt;
import com.pickip.auth.domain.SocialProvider;
import com.pickip.auth.domain.User;
import com.pickip.auth.domain.UserStatus;
import com.pickip.auth.oauth.SocialOAuthClientRegistry;
import com.pickip.auth.oauth.SocialProfile;
import com.pickip.auth.repository.RefreshTokenRepository;
import com.pickip.auth.repository.SocialAccountRepository;
import com.pickip.auth.repository.SocialLoginAttemptRepository;
import com.pickip.auth.repository.UserRepository;
import com.pickip.common.exception.ApiException;
import com.pickip.common.persistence.TransactionKeyLock;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;

@Service
public class AuthService {

    private final AuthProperties properties;
    private final SocialOAuthClientRegistry clientRegistry;
    private final TokenCryptoService tokenCryptoService;
    private final JwtTokenService jwtTokenService;
    private final UserRepository userRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SocialLoginAttemptRepository loginAttemptRepository;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final TransactionKeyLock keyLock;

    public AuthService(AuthProperties properties,
                       SocialOAuthClientRegistry clientRegistry,
                       TokenCryptoService tokenCryptoService,
                       JwtTokenService jwtTokenService,
                       UserRepository userRepository,
                       SocialAccountRepository socialAccountRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       SocialLoginAttemptRepository loginAttemptRepository,
                       Clock clock, PlatformTransactionManager transactionManager, TransactionKeyLock keyLock) {
        this.properties = properties;
        this.clientRegistry = clientRegistry;
        this.tokenCryptoService = tokenCryptoService;
        this.jwtTokenService = jwtTokenService;
        this.userRepository = userRepository;
        this.socialAccountRepository = socialAccountRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.loginAttemptRepository = loginAttemptRepository;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
        this.keyLock = keyLock;
    }

    @Transactional
    public URI beginSocialLogin(SocialProvider provider, String appRedirectUri, String codeChallenge) {
        validateAppRedirectUri(appRedirectUri);
        tokenCryptoService.validateCodeChallenge(codeChallenge);

        Instant now = clock.instant();
        String state = tokenCryptoService.randomToken();
        loginAttemptRepository.save(new SocialLoginAttempt(
                provider,
                tokenCryptoService.hash(state),
                codeChallenge,
                appRedirectUri,
                now.plus(properties.loginAttemptTtl()),
                now
        ));
        return clientRegistry.get(provider).buildAuthorizationUri(state);
    }

    public URI completeSocialLogin(SocialProvider provider, String authorizationCode, String state) {
        String stateHash = tokenCryptoService.hash(state);
        transactions.executeWithoutResult(ignored -> {
            Instant now = clock.instant();
            SocialLoginAttempt attempt = loginAttemptRepository.findByStateHashForUpdate(stateHash)
                    .orElseThrow(() -> invalidSocialLogin("로그인 state가 올바르지 않습니다."));
            if (attempt.getProvider() != provider || !attempt.canCompleteAt(now)) {
                throw invalidSocialLogin("만료되었거나 이미 사용된 로그인 요청입니다.");
            }
            attempt.claim(now);
        });
        SocialProfile profile = clientRegistry.get(provider).fetchProfile(authorizationCode);
        return transactions.execute(ignored -> {
            Instant now = clock.instant();
            SocialLoginAttempt attempt = loginAttemptRepository.findByStateHashForUpdate(stateHash)
                    .orElseThrow(() -> invalidSocialLogin("로그인 state가 올바르지 않습니다."));
            if (attempt.getProvider() != provider || !attempt.canFinalizeAt(now)) {
                throw invalidSocialLogin("만료되었거나 이미 사용된 로그인 요청입니다.");
            }
            User user = findOrCreateUser(provider, profile, now);
            ensureActive(user);
            String exchangeCode = tokenCryptoService.randomToken();
            attempt.complete(user.getId(), tokenCryptoService.hash(exchangeCode),
                    now.plus(properties.exchangeCodeTtl()), now);
            return UriComponentsBuilder.fromUriString(attempt.getAppRedirectUri())
                    .queryParam("code", exchangeCode)
                    .queryParam("codeChallenge", attempt.getCodeChallenge())
                    .build().encode().toUri();
        });
    }

    @Transactional
    public AuthTokens exchange(String exchangeCode, String codeVerifier, String deviceId) {
        Instant now = clock.instant();
        SocialLoginAttempt attempt = loginAttemptRepository
                .findByExchangeCodeHashForUpdate(tokenCryptoService.hash(exchangeCode))
                .orElseThrow(() -> invalidExchange("교환 코드가 올바르지 않습니다."));
        if (!attempt.canConsumeAt(now)) {
            throw invalidExchange("만료되었거나 이미 사용된 교환 코드입니다.");
        }
        if (!tokenCryptoService.matchesPkce(codeVerifier, attempt.getCodeChallenge())) {
            throw invalidExchange("PKCE 검증에 실패했습니다.");
        }

        User user = requireActiveUser(attempt.getUserId());
        attempt.consume(now);
        return issueTokens(user.getId(), deviceId, now);
    }

    @Transactional
    public AuthTokens refresh(String rawRefreshToken) {
        Instant now = clock.instant();
        RefreshToken refreshToken = refreshTokenRepository
                .findByTokenHashForUpdate(tokenCryptoService.hash(rawRefreshToken))
                .orElseThrow(() -> invalidRefreshToken("Refresh Token이 올바르지 않습니다."));
        if (!refreshToken.isUsableAt(now)) {
            throw invalidRefreshToken("만료되었거나 폐기된 Refresh Token입니다.");
        }

        User user = requireActiveUser(refreshToken.getUserId());
        refreshToken.revoke(now);
        return issueTokens(user.getId(), refreshToken.getDeviceId(), now);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenRepository.findByTokenHashForUpdate(tokenCryptoService.hash(rawRefreshToken))
                .ifPresent(token -> token.revoke(clock.instant()));
    }

    @Transactional(readOnly = true)
    public AuthenticatedUser getUser(Long userId) {
        return AuthenticatedUser.from(requireActiveUser(userId));
    }

    private User findOrCreateUser(SocialProvider provider, SocialProfile profile, Instant now) {
        if (profile.providerUserId() == null || profile.providerUserId().isBlank()
                || profile.providerUserId().length() > 255
                || tooLong(profile.email(), 320) || tooLong(profile.displayName(), 100)
                || tooLong(profile.profileImageUrl(), 2048)) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_SOCIAL_PROFILE", "소셜 사용자 정보가 올바르지 않습니다.");
        }
        keyLock.lock("social:" + provider.name(), profile.providerUserId());
        return socialAccountRepository.findByProviderAndProviderUserId(provider, profile.providerUserId())
                .map(account -> updateExistingUser(account, profile, now))
                .orElseGet(() -> createUser(provider, profile, now));
    }

    private boolean tooLong(String value, int maximum) { return value != null && value.length() > maximum; }

    private User updateExistingUser(SocialAccount account, SocialProfile profile, Instant now) {
        User user = userRepository.findById(account.getUserId())
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "BROKEN_SOCIAL_ACCOUNT_REFERENCE",
                        "소셜 계정과 연결된 사용자를 찾을 수 없습니다."));
        user.updateProfile(profile.email(), profile.displayName(), profile.profileImageUrl(), now);
        account.updateEmail(profile.email(), now);
        return user;
    }

    private User createUser(SocialProvider provider, SocialProfile profile, Instant now) {
        User user = userRepository.save(new User(profile.email(), profile.displayName(), profile.profileImageUrl(), now));
        socialAccountRepository.save(new SocialAccount(
                user.getId(), provider, profile.providerUserId(), profile.email(), now
        ));
        return user;
    }

    private AuthTokens issueTokens(Long userId, String deviceId, Instant now) {
        JwtTokenService.AccessToken accessToken = jwtTokenService.issue(userId);
        String rawRefreshToken = tokenCryptoService.randomToken();
        Instant refreshExpiresAt = now.plus(properties.refreshTokenTtl());
        refreshTokenRepository.save(new RefreshToken(
                userId,
                tokenCryptoService.hash(rawRefreshToken),
                normalizeDeviceId(deviceId),
                refreshExpiresAt,
                now
        ));
        return new AuthTokens(accessToken.value(), rawRefreshToken, "Bearer",
                accessToken.expiresAt(), refreshExpiresAt);
    }

    private User requireActiveUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "사용자를 찾을 수 없습니다."));
        ensureActive(user);
        return user;
    }

    private void ensureActive(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "USER_NOT_ACTIVE", "사용할 수 없는 계정입니다.");
        }
    }

    private void validateAppRedirectUri(String appRedirectUri) {
        if (!properties.allowedAppRedirectUris().contains(appRedirectUri)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_APP_REDIRECT_URI", "허용되지 않은 앱 Redirect URI입니다.");
        }
    }

    private String normalizeDeviceId(String deviceId) {
        return deviceId == null || deviceId.isBlank() ? null : deviceId;
    }

    private ApiException invalidSocialLogin(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SOCIAL_LOGIN", message);
    }

    private ApiException invalidExchange(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_EXCHANGE_CODE", message);
    }

    private ApiException invalidRefreshToken(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", message);
    }
}
