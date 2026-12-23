package com.pickip.platform.service;

import com.pickip.auth.service.AuthService;
import com.pickip.auth.service.TokenCryptoService;
import com.pickip.common.exception.ApiException;
import com.pickip.common.persistence.TransactionKeyLock;
import com.pickip.platform.config.PlatformProperties;
import com.pickip.platform.domain.*;
import com.pickip.platform.oauth.PlatformOAuthClient;
import com.pickip.platform.oauth.PlatformOAuthClientRegistry;
import com.pickip.platform.oauth.discord.DiscordOAuthClient;
import com.pickip.platform.oauth.discord.DiscordMemberGrant;
import com.pickip.platform.repository.PlatformConnectionAttemptRepository;
import com.pickip.platform.repository.PlatformConnectionRepository;
import com.pickip.platform.repository.PlatformInstallationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Comparator;

@Service
public class PlatformConnectionService {
    private final PlatformProperties properties;
    private final PlatformOAuthClientRegistry clients;
    private final PlatformConnectionRepository connections;
    private final PlatformInstallationRepository installations;
    private final PlatformConnectionAttemptRepository attempts;
    private final TokenCryptoService tokens;
    private final CredentialCipher cipher;
    private final PlatformEventQueue eventQueue;
    private final AuthService auth;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final TransactionKeyLock keyLock;
    private final ObjectProvider<DiscordOAuthClient> discord;

    public PlatformConnectionService(PlatformProperties properties, PlatformOAuthClientRegistry clients,
                                     PlatformConnectionRepository connections, PlatformInstallationRepository installations,
                                     PlatformConnectionAttemptRepository attempts,
                                     TokenCryptoService tokens, CredentialCipher cipher,
                                     PlatformEventQueue eventQueue, AuthService auth, Clock clock,
                                     PlatformTransactionManager transactionManager, TransactionKeyLock keyLock,
                                     ObjectProvider<DiscordOAuthClient> discord) {
        this.properties = properties;
        this.clients = clients;
        this.connections = connections;
        this.installations = installations;
        this.attempts = attempts;
        this.tokens = tokens;
        this.cipher = cipher;
        this.eventQueue = eventQueue;
        this.auth = auth;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
        this.keyLock = keyLock;
        this.discord = discord;
    }

    @Transactional
    public URI begin(Long userId, PlatformProvider provider) {
        return begin(userId, provider, properties.appRedirectUri());
    }

    @Transactional
    public URI beginForWeb(Long userId, PlatformProvider provider) {
        return begin(userId, provider, properties.webRedirectUri());
    }

    private URI begin(Long userId, PlatformProvider provider, String returnUri) {
        auth.getUser(userId);
        PlatformOAuthClient client = clients.get(provider);
        Instant now = clock.instant();
        String state = tokens.randomToken();
        attempts.save(new PlatformConnectionAttempt(userId, provider, tokens.hash(state),
                now.plus(properties.connectionAttemptTtl()), now, returnUri));
        return client.buildAuthorizationUri(state);
    }

    @Transactional
    public URI beginDiscordChoice(Long userId, boolean web) {
        auth.getUser(userId);
        discordClient();
        Instant now = clock.instant();
        String ticket = tokens.randomToken();
        attempts.save(PlatformConnectionAttempt.discordChoice(userId, tokens.hash(ticket),
                now.plus(properties.connectionAttemptTtl()), now,
                web ? properties.webRedirectUri() : properties.appRedirectUri()));
        return discordFlowUri("start", ticket);
    }

    @Transactional
    public URI authorizeDiscordChoice(String ticket, boolean member) {
        PlatformConnectionAttempt attempt = discordAttempt(tokens.hash(ticket));
        Instant now = clock.instant();
        if (!attempt.canChooseDiscordModeAt(now)) throw invalidAttempt();
        auth.getUser(attempt.getUserId());
        DiscordOAuthClient client = discordClient();
        String state = tokens.randomToken();
        attempt.chooseDiscordMode(member, tokens.hash(state), now.plus(properties.connectionAttemptTtl()));
        return member ? client.buildMemberAuthorizationUri(state) : client.buildAuthorizationUri(state);
    }

    public URI complete(PlatformProvider provider, String code, String state) {
        String stateHash = tokens.hash(state);
        ConnectionFlow flow = transactions.execute(ignored -> {
            Instant now = clock.instant();
            PlatformConnectionAttempt attempt = attempts.findByStateHashForUpdate(stateHash)
                    .orElseThrow(this::invalidAttempt);
            if (attempt.getProvider() != provider || attempt.getFlow() == ConnectionFlow.DISCORD_CHOICE
                    || !attempt.canConsumeAt(now)) {
                throw invalidAttempt();
            }
            auth.getUser(attempt.getUserId());
            attempt.claim(now);
            return attempt.getFlow();
        });
        if (flow == ConnectionFlow.DISCORD_MEMBER) {
            return prepareDiscordSelection(stateHash, discordClient().exchangeMember(code));
        }
        ConnectedWorkspace workspace = clients.get(provider).exchange(code);
        validateWorkspace(workspace);
        return transactions.execute(ignored -> finishConnection(provider, stateHash, workspace));
    }

    private URI prepareDiscordSelection(String stateHash, DiscordMemberGrant grant) {
        String ticket = tokens.randomToken();
        return transactions.execute(ignored -> {
            Instant now = clock.instant();
            PlatformConnectionAttempt attempt = discordAttempt(stateHash);
            if (attempt.getFlow() != ConnectionFlow.DISCORD_MEMBER || !attempt.canFinalizeAt(now)) {
                throw invalidAttempt();
            }
            auth.getUser(attempt.getUserId());
            List<String> guildIds = eligibleDiscordGuilds(grant.guildIds()).stream()
                    .map(DiscordGuildOption::id).toList();
            attempt.prepareDiscordSelection(grant.userId(), guildIds, tokens.hash(ticket),
                    now.plus(properties.connectionAttemptTtl()));
            return discordFlowUri("select", ticket);
        });
    }

    @Transactional
    public List<DiscordGuildOption> discordGuildOptions(String ticket) {
        PlatformConnectionAttempt attempt = discordAttempt(tokens.hash(ticket));
        if (!attempt.canSelectDiscordGuildAt(clock.instant())) throw invalidAttempt();
        auth.getUser(attempt.getUserId());
        return eligibleDiscordGuilds(attempt.getDiscordGuildIds());
    }

    public URI selectDiscordGuild(String ticket, String guildId) {
        String stateHash = tokens.hash(ticket);
        String discordUserId = transactions.execute(ignored -> {
            PlatformConnectionAttempt attempt = discordAttempt(stateHash);
            if (!attempt.canSelectDiscordGuildAt(clock.instant())) throw invalidAttempt();
            auth.getUser(attempt.getUserId());
            if (!attempt.getDiscordGuildIds().contains(guildId)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "DISCORD_GUILD_NOT_ELIGIBLE", "연결할 수 없는 Discord 서버입니다.");
            }
            attempt.selectDiscordGuild(guildId);
            return attempt.getDiscordUserId();
        });
        try {
            ConnectedWorkspace workspace = discordClient().verifyMemberWorkspace(guildId, discordUserId);
            validateWorkspace(workspace);
            return transactions.execute(ignored -> finishConnection(PlatformProvider.DISCORD, stateHash, workspace));
        } catch (RuntimeException exception) {
            transactions.executeWithoutResult(ignored -> attempts.findByStateHashForUpdate(stateHash)
                    .filter(attempt -> attempt.canFinalizeAt(clock.instant())
                            && guildId.equals(attempt.getSelectedDiscordGuildId()))
                    .ifPresent(PlatformConnectionAttempt::releaseDiscordGuildSelection));
            throw exception;
        }
    }

    @Transactional
    public URI cancelDiscordChoice(String ticket) {
        PlatformConnectionAttempt attempt = discordAttempt(tokens.hash(ticket));
        Instant now = clock.instant();
        if (!attempt.canChooseDiscordModeAt(now) && !(attempt.getFlow() == ConnectionFlow.DISCORD_MEMBER
                && attempt.canFinalizeAt(now) && attempt.getDiscordUserId() != null)) throw invalidAttempt();
        return denyAttempt(attempt, now);
    }

    public record DiscordGuildOption(String id, String name) {}

    private List<DiscordGuildOption> eligibleDiscordGuilds(List<String> guildIds) {
        if (guildIds.isEmpty()) return List.of();
        return installations.findAllByProviderAndExternalWorkspaceIdIn(PlatformProvider.DISCORD, guildIds).stream()
                .map(installation -> new DiscordGuildOption(installation.getExternalWorkspaceId(),
                        installation.getExternalWorkspaceName()))
                .sorted(Comparator.comparing(DiscordGuildOption::name).thenComparing(DiscordGuildOption::id)).toList();
    }

    private PlatformConnectionAttempt discordAttempt(String stateHash) {
        return attempts.findByStateHashForUpdate(stateHash)
                .filter(attempt -> attempt.getProvider() == PlatformProvider.DISCORD)
                .orElseThrow(this::invalidAttempt);
    }

    private DiscordOAuthClient discordClient() {
        clients.get(PlatformProvider.DISCORD);
        return discord.getObject();
    }

    private URI discordFlowUri(String phase, String ticket) {
        return UriComponentsBuilder.fromUriString(properties.webRedirectUri())
                .replacePath("/discord/connect").replaceQuery(null).fragment(phase + "=" + ticket)
                .build().encode().toUri();
    }

    private void validateWorkspace(ConnectedWorkspace workspace) {
        if (workspace == null || blank(workspace.workspaceId()) || blank(workspace.workspaceName())
                || blank(workspace.userId()) || blank(workspace.credential())
                || workspace.workspaceId().length() > 255 || workspace.workspaceName().length() > 255
                || workspace.userId().length() > 255) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_PLATFORM_WORKSPACE", "플랫폼 연결 결과가 올바르지 않습니다.");
        }
    }

    @Transactional
    public URI deny(PlatformProvider provider, String state) {
        PlatformConnectionAttempt attempt = attempts.findByStateHashForUpdate(tokens.hash(state))
                .orElseThrow(this::invalidAttempt);
        Instant now = clock.instant();
        if (attempt.getProvider() != provider || attempt.getFlow() == ConnectionFlow.DISCORD_CHOICE || !attempt.canConsumeAt(now)) {
            throw invalidAttempt();
        }
        return denyAttempt(attempt, now);
    }

    private URI denyAttempt(PlatformConnectionAttempt attempt, Instant now) {
        attempt.consume(now);
        return UriComponentsBuilder.fromUriString(attempt.getReturnUri())
                .queryParam("provider", attempt.getProvider().name().toLowerCase(java.util.Locale.ROOT))
                .queryParam("error", "authorization_denied")
                .build().encode().toUri();
    }

    private URI finishConnection(PlatformProvider provider, String stateHash, ConnectedWorkspace workspace) {
        Instant now = clock.instant();
        PlatformConnectionAttempt attempt = attempts.findByStateHashForUpdate(stateHash)
                .orElseThrow(this::invalidAttempt);
        if (attempt.getProvider() != provider || !attempt.canFinalizeAt(now)) {
            throw invalidAttempt();
        }
        if (attempt.getFlow() == ConnectionFlow.DISCORD_MEMBER
                && (!workspace.workspaceId().equals(attempt.getSelectedDiscordGuildId())
                || !workspace.userId().equals(attempt.getDiscordUserId()))) throw invalidAttempt();
        auth.getUser(attempt.getUserId());
        keyLock.lock("platform:" + provider.name(), workspace.workspaceId());
        connections.findByProviderAndExternalWorkspaceIdAndExternalUserIdAndStatusIn(
                        provider, workspace.workspaceId(), workspace.userId(),
                        List.of(ConnectionStatus.CONNECTED, ConnectionStatus.ERROR))
                .filter(existing -> !existing.getUserId().equals(attempt.getUserId()))
                .ifPresent(existing -> {
                    throw new ApiException(HttpStatus.CONFLICT, "PLATFORM_USER_ALREADY_CONNECTED",
                            "이미 다른 PICKIP 계정에 연결된 플랫폼 사용자입니다.");
                });
        var existingInstallation = installations.findForUpdate(provider, workspace.workspaceId());
        boolean memberFlow = attempt.getFlow() == ConnectionFlow.DISCORD_MEMBER;
        if (memberFlow && existingInstallation.isEmpty()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "DISCORD_GUILD_NOT_ELIGIBLE", "연결할 수 없는 Discord 서버입니다.");
        }
        boolean refreshInstallation = !memberFlow || existingInstallation
                .filter(existing -> existing.getStatus() == ConnectionStatus.CONNECTED)
                .filter(existing -> matchesCredential(existing, workspace.credential())).isEmpty();
        PlatformInstallation installation = existingInstallation.orElseGet(() -> installations.save(
                new PlatformInstallation(provider, workspace, cipher.encrypt(workspace.credential()), now)));
        if (refreshInstallation && existingInstallation.isPresent()) {
            installation.reconnect(workspace, cipher.encrypt(workspace.credential()), now);
        }
        PlatformConnection connection = connections.findByUserIdAndProviderAndExternalWorkspaceId(
                        attempt.getUserId(), provider, workspace.workspaceId())
                .map(existing -> {
                    existing.reconnect(workspace, installation.getId(), now);
                    return existing;
                })
                .orElseGet(() -> connections.save(new PlatformConnection(
                        attempt.getUserId(), provider, workspace, installation.getId(), now)));
        List<PlatformConnection> workspaceConnections = refreshInstallation
                ? connections.findAllByInstallationId(installation.getId()) : List.of(connection);
        workspaceConnections.stream()
                .filter(existing -> existing.getStatus() == ConnectionStatus.ERROR)
                .forEach(existing -> existing.recover(now));
        List<Long> activeConnections = workspaceConnections.stream()
                .filter(existing -> existing.getStatus() == ConnectionStatus.CONNECTED)
                .map(PlatformConnection::getId)
                .toList();
        eventQueue.resume(activeConnections, now);
        attempt.consume(now);
        return UriComponentsBuilder.fromUriString(attempt.getReturnUri())
                .queryParam("provider", provider.name().toLowerCase(java.util.Locale.ROOT))
                .queryParam("connectionId", connection.getId())
                .build().encode().toUri();
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }

    private boolean matchesCredential(PlatformInstallation installation, String credential) {
        try {
            return credential.equals(cipher.decrypt(installation.getEncryptedCredential()));
        } catch (IllegalStateException exception) {
            return false;
        }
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
            eventQueue.discard(connectionId);
            if (connections.countByInstallationIdAndStatusIn(installation.getId(),
                    List.of(ConnectionStatus.CONNECTED, ConnectionStatus.ERROR)) == 0) {
                installation.deactivate(clock.instant());
            }
        }
    }

    private ApiException invalidAttempt() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CONNECTION_STATE", "만료되었거나 이미 사용된 연결 요청입니다.");
    }
}
