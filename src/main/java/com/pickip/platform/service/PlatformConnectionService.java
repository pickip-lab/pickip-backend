package com.pickip.platform.service;

import com.pickip.auth.service.AuthService;
import com.pickip.auth.service.TokenCryptoService;
import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.PlatformProperties;
import com.pickip.platform.domain.*;
import com.pickip.platform.oauth.PlatformOAuthClient;
import com.pickip.platform.oauth.PlatformOAuthClientRegistry;
import com.pickip.platform.repository.PlatformConnectionAttemptRepository;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.platform.repository.PlatformInstallationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class PlatformConnectionService {
    private final PlatformProperties properties;
    private final PlatformOAuthClientRegistry clients;
    private final PlatformConnectionRepository connections;
    private final PlatformInstallationRepository installations;
    private final PlatformConnectionAttemptRepository attempts;
    private final TokenCryptoService tokens;
    private final CredentialCipher cipher;
    private final AuthService auth;
    private final Clock clock;

    public PlatformConnectionService(PlatformProperties properties, PlatformOAuthClientRegistry clients,
                                     PlatformConnectionRepository connections, PlatformInstallationRepository installations,
                                     PlatformConnectionAttemptRepository attempts,
                                     TokenCryptoService tokens, CredentialCipher cipher, AuthService auth, Clock clock) {
        this.properties = properties;
        this.clients = clients;
        this.connections = connections;
        this.installations = installations;
        this.attempts = attempts;
        this.tokens = tokens;
        this.cipher = cipher;
        this.auth = auth;
        this.clock = clock;
    }

    @Transactional
    public URI begin(Long userId, PlatformProvider provider) {
        auth.getUser(userId);
        PlatformOAuthClient client = clients.get(provider);
        Instant now = clock.instant();
        String state = tokens.randomToken();
        attempts.save(new PlatformConnectionAttempt(userId, provider, tokens.hash(state),
                now.plus(properties.connectionAttemptTtl()), now));
        return client.buildAuthorizationUri(state);
    }

    @Transactional
    public URI complete(PlatformProvider provider, String code, String state) {
        Instant now = clock.instant();
        PlatformConnectionAttempt attempt = attempts.findByStateHashForUpdate(tokens.hash(state))
                .orElseThrow(() -> invalidAttempt());
        if (attempt.getProvider() != provider || !attempt.canConsumeAt(now)) {
            throw invalidAttempt();
        }
        auth.getUser(attempt.getUserId());
        ConnectedWorkspace workspace = clients.get(provider).exchange(code);
        connections.findByProviderAndExternalWorkspaceIdAndExternalUserIdAndStatus(
                        provider, workspace.workspaceId(), workspace.userId(), ConnectionStatus.CONNECTED)
                .filter(existing -> !existing.getUserId().equals(attempt.getUserId()))
                .ifPresent(existing -> {
                    throw new ApiException(HttpStatus.CONFLICT, "PLATFORM_USER_ALREADY_CONNECTED",
                            "이미 다른 PICKIP 계정에 연결된 플랫폼 사용자입니다.");
                });
        String encrypted = cipher.encrypt(workspace.credential());
        PlatformInstallation installation = installations.findForUpdate(provider, workspace.workspaceId())
                .map(existing -> {
                    existing.reconnect(workspace, encrypted, now);
                    return existing;
                })
                .orElseGet(() -> installations.save(new PlatformInstallation(provider, workspace, encrypted, now)));
        PlatformConnection connection = connections.findByUserIdAndProviderAndExternalWorkspaceId(
                        attempt.getUserId(), provider, workspace.workspaceId())
                .map(existing -> {
                    existing.reconnect(workspace, installation.getId(), now);
                    return existing;
                })
                .orElseGet(() -> connections.save(new PlatformConnection(
                        attempt.getUserId(), provider, workspace, installation.getId(), now)));
        attempt.consume(now);
        return UriComponentsBuilder.fromUriString(properties.appRedirectUri())
                .queryParam("provider", provider.name().toLowerCase(java.util.Locale.ROOT))
                .queryParam("connectionId", connection.getId())
                .build().encode().toUri();
    }

    @Transactional(readOnly = true)
    public List<PlatformConnection> list(Long userId) {
        auth.getUser(userId);
        return connections.findAllByUserIdOrderByIdDesc(userId);
    }

    @Transactional
    public void disconnect(Long userId, Long connectionId) {
        auth.getUser(userId);
        PlatformConnection connection = connections.findByIdAndUserId(connectionId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONNECTION_NOT_FOUND", "연결을 찾을 수 없습니다."));
        if (connection.getStatus() != ConnectionStatus.DISCONNECTED) {
            PlatformInstallation installation = installations.findByIdForUpdate(connection.getInstallationId())
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "BROKEN_INSTALLATION_REFERENCE",
                            "연결된 플랫폼 설치를 찾을 수 없습니다."));
            connection.disconnect(clock.instant());
            if (connections.countByInstallationIdAndStatus(installation.getId(), ConnectionStatus.CONNECTED) == 0) {
                installation.deactivate(clock.instant());
            }
        }
    }

    private ApiException invalidAttempt() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CONNECTION_STATE", "만료되었거나 이미 사용된 연결 요청입니다.");
    }
}
