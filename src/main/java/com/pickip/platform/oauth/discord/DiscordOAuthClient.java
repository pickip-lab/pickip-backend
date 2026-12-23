package com.pickip.platform.oauth.discord;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.config.DiscordProperties;
import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.oauth.PlatformOAuthClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.discord", name = "enabled", havingValue = "true")
public class DiscordOAuthClient implements PlatformOAuthClient {
    private static final Logger log = LoggerFactory.getLogger(DiscordOAuthClient.class);
    private static final String SCOPES = "bot identify guilds.members.read";
    private static final String MEMBER_SCOPES = "identify guilds";
    private static final String BOT_PERMISSIONS = "66560"; // VIEW_CHANNEL | READ_MESSAGE_HISTORY

    private final DiscordProperties properties;
    private final RestClient client;

    public DiscordOAuthClient(DiscordProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @Override public PlatformProvider provider() { return PlatformProvider.DISCORD; }

    @Override
    public URI buildAuthorizationUri(String state) {
        return authorizationUri(state, SCOPES)
                .queryParam("permissions", BOT_PERMISSIONS)
                .queryParam("integration_type", "0")
                .build().encode().toUri();
    }

    public URI buildMemberAuthorizationUri(String state) {
        return authorizationUri(state, MEMBER_SCOPES).build().encode().toUri();
    }

    private UriComponentsBuilder authorizationUri(String state, String scopes) {
        return UriComponentsBuilder.fromUriString(properties.authorizationUri())
                .queryParam("response_type", "code")
                .queryParam("client_id", properties.clientId())
                .queryParam("scope", scopes)
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("state", state);
    }

    @Override
    public ConnectedWorkspace exchange(String code) {
        DiscordOAuthResponse grant = exchangeCode(code);
        if (grant == null || !"Bearer".equalsIgnoreCase(grant.tokenType())
                || blank(grant.accessToken()) || grant.guild() == null
                || !snowflake(grant.guild().id()) || !hasRequiredScopes(grant.scope(), "identify", "guilds.members.read")) {
            throw invalidGrant("token_grant");
        }

        DiscordUserResponse user = currentUser(grant.accessToken());
        if (user == null || !snowflake(user.id())) throw invalidGrant("user_identity");
        verifyMember(grant.accessToken(), grant.guild().id(), user.id());
        DiscordGuildResponse guild = verifyBotGuild(grant.guild().id());
        String name = blank(guild.name()) ? grant.guild().name() : guild.name();
        if (blank(name)) name = guild.id();
        if (name.length() > 255) throw invalidGrant("guild_name");
        return new ConnectedWorkspace(guild.id(), name, user.id(), properties.botToken());
    }

    public DiscordMemberGrant exchangeMember(String code) {
        DiscordOAuthResponse grant = exchangeCode(code);
        if (grant == null || !"Bearer".equalsIgnoreCase(grant.tokenType()) || blank(grant.accessToken())
                || !hasRequiredScopes(grant.scope(), "identify", "guilds")) {
            throw invalidGrant("member_grant");
        }
        DiscordUserResponse user = currentUser(grant.accessToken());
        if (user == null || !snowflake(user.id())) throw invalidGrant("user_identity");
        DiscordGuildResponse[] guilds;
        try {
            guilds = client.get().uri(properties.currentGuildsUri())
                    .headers(headers -> headers.setBearerAuth(grant.accessToken()))
                    .retrieve().body(DiscordGuildResponse[].class);
        } catch (RestClientException exception) {
            throw invalidGrant("member_guilds");
        }
        if (guilds == null || guilds.length > 200 || Arrays.stream(guilds)
                .anyMatch(guild -> guild == null || !snowflake(guild.id()))) {
            throw invalidGrant("member_guilds");
        }
        return new DiscordMemberGrant(user.id(), Arrays.stream(guilds).map(DiscordGuildResponse::id).distinct().toList());
    }

    public ConnectedWorkspace verifyMemberWorkspace(String guildId, String userId) {
        if (!snowflake(guildId) || !snowflake(userId)) throw invalidGrant("member_identity");
        DiscordGuildResponse guild = verifyBotGuild(guildId);
        try {
            DiscordMemberResponse member = client.get().uri(properties.botMemberUri(), guildId, userId)
                    .headers(headers -> headers.set("Authorization", "Bot " + properties.botToken()))
                    .retrieve().body(DiscordMemberResponse.class);
            if (member == null || member.user() == null || !userId.equals(member.user().id())) {
                throw invalidGrant("member_identity");
            }
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) {
                throw new ApiException(FORBIDDEN, "DISCORD_GUILD_MEMBERSHIP_REQUIRED",
                        "선택한 Discord 서버의 멤버만 연결할 수 있습니다.");
            }
            throw invalidGrant("bot_member");
        } catch (RestClientException exception) {
            throw invalidGrant("bot_member");
        }
        String name = blank(guild.name()) ? guild.id() : guild.name();
        if (name.length() > 255) throw invalidGrant("guild_name");
        return new ConnectedWorkspace(guild.id(), name, userId, properties.botToken());
    }

    private DiscordOAuthResponse exchangeCode(String code) {
        try {
            var form = new LinkedMultiValueMap<String, String>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            form.add("redirect_uri", properties.redirectUri());
            return client.post().uri(properties.tokenUri())
                    .headers(headers -> headers.setBasicAuth(properties.clientId(), properties.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(DiscordOAuthResponse.class);
        } catch (RestClientException exception) {
            throw invalidGrant("token_exchange");
        }
    }

    private DiscordUserResponse currentUser(String token) {
        try {
            return client.get().uri(properties.currentUserUri())
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(DiscordUserResponse.class);
        } catch (RestClientException exception) {
            throw invalidGrant("current_user");
        }
    }

    private void verifyMember(String token, String guildId, String userId) {
        try {
            DiscordMemberResponse member = client.get().uri(properties.currentMemberUri(), guildId)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(DiscordMemberResponse.class);
            if (member == null || member.user() == null || !userId.equals(member.user().id())) {
                throw invalidGrant("member_identity");
            }
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) {
                throw new ApiException(FORBIDDEN, "DISCORD_GUILD_MEMBERSHIP_REQUIRED",
                        "선택한 Discord 서버의 멤버만 연결할 수 있습니다.");
            }
            throw invalidGrant("guild_member");
        } catch (RestClientException exception) {
            throw invalidGrant("guild_member");
        }
    }

    private DiscordGuildResponse verifyBotGuild(String guildId) {
        try {
            DiscordGuildResponse guild = client.get().uri(properties.botGuildUri(), guildId)
                    .headers(headers -> headers.set("Authorization", "Bot " + properties.botToken()))
                    .retrieve().body(DiscordGuildResponse.class);
            if (guild == null || !guildId.equals(guild.id())) throw invalidGrant("bot_guild_identity");
            return guild;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 403 || exception.getStatusCode().value() == 404) {
                throw new ApiException(CONFLICT, "DISCORD_BOT_NOT_INSTALLED",
                        "선택한 Discord 서버에서 PICKIP 봇을 확인할 수 없습니다.");
            }
            throw invalidGrant("bot_guild");
        } catch (RestClientException exception) {
            throw invalidGrant("bot_guild");
        }
    }

    private boolean hasRequiredScopes(String granted, String... required) {
        if (blank(granted)) return false;
        List<String> scopes = Arrays.asList(granted.trim().split("\\s+"));
        // Discord handles bot installation independently from the user access token scopes.
        return scopes.containsAll(List.of(required));
    }

    private boolean snowflake(String id) {
        return id != null && id.matches("[0-9]{1,20}");
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }

    private ApiException invalidGrant(String stage) {
        log.warn("Discord OAuth verification failed at {}", stage);
        return new ApiException(BAD_GATEWAY, "DISCORD_OAUTH_ERROR", "Discord 서버 연결 결과를 확인하지 못했습니다.");
    }
}
