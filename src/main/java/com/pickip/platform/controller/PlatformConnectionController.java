package com.pickip.platform.controller;

import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.dto.PlatformConnectionResponse;
import com.pickip.platform.service.PlatformConnectionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/platform-connections")
public class PlatformConnectionController {
    private final PlatformConnectionService service;

    public PlatformConnectionController(PlatformConnectionService service) { this.service = service; }

    @PostMapping("/{provider}/web/authorize")
    public WebAuthorizationResponse authorizeWeb(JwtAuthenticationToken authentication, @PathVariable String provider) {
        PlatformProvider platform = provider(provider);
        Long userId = userId(authentication);
        return new WebAuthorizationResponse((platform == PlatformProvider.DISCORD
                ? service.beginDiscordChoice(userId, true) : service.beginForWeb(userId, platform)).toString());
    }

    public record WebAuthorizationResponse(String authorizationUrl) {}

    @PostMapping("/{provider}/app/authorize")
    public WebAuthorizationResponse authorizeApp(JwtAuthenticationToken authentication, @PathVariable String provider) {
        PlatformProvider platform = provider(provider);
        Long userId = userId(authentication);
        return new WebAuthorizationResponse((platform == PlatformProvider.DISCORD
                ? service.beginDiscordChoice(userId, false) : service.begin(userId, platform)).toString());
    }

    public enum DiscordMode { INSTALL, MEMBER }
    public record DiscordChoiceRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String ticket,
                                       @NotNull DiscordMode mode) {}
    public record DiscordTicketRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String ticket) {}
    public record DiscordGuildRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String ticket,
                                      @NotNull @Pattern(regexp = "[0-9]{1,20}") String guildId) {}
    public record DiscordReturnResponse(String returnUrl) {}

    @PostMapping("/discord/flow/authorize")
    public WebAuthorizationResponse authorizeDiscordFlow(@Valid @RequestBody DiscordChoiceRequest request) {
        return new WebAuthorizationResponse(service.authorizeDiscordChoice(request.ticket(),
                request.mode() == DiscordMode.MEMBER).toString());
    }

    @PostMapping("/discord/flow/guilds")
    public List<PlatformConnectionService.DiscordGuildOption> discordGuilds(@Valid @RequestBody DiscordTicketRequest request) {
        return service.discordGuildOptions(request.ticket());
    }

    @PostMapping("/discord/flow/connect")
    public DiscordReturnResponse connectDiscordGuild(@Valid @RequestBody DiscordGuildRequest request) {
        return new DiscordReturnResponse(service.selectDiscordGuild(request.ticket(), request.guildId()).toString());
    }

    @PostMapping("/discord/flow/cancel")
    public DiscordReturnResponse cancelDiscordFlow(@Valid @RequestBody DiscordTicketRequest request) {
        return new DiscordReturnResponse(service.cancelDiscordChoice(request.ticket()).toString());
    }

    @GetMapping("/slack/authorize")
    public ResponseEntity<Void> authorize(JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.begin(userId(authentication), PlatformProvider.SLACK)).build();
    }

    @GetMapping("/slack/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam String state,
                                         @RequestParam(required = false) String error) {
        if (error != null) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(service.deny(PlatformProvider.SLACK, state)).build();
        }
        if (code == null || code.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SLACK_CALLBACK", "Slack 인증 코드가 없습니다.");
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.complete(PlatformProvider.SLACK, code, state)).build();
    }

    @GetMapping("/discord/authorize")
    public ResponseEntity<Void> authorizeDiscord(JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.begin(userId(authentication), PlatformProvider.DISCORD)).build();
    }

    @GetMapping("/discord/callback")
    public ResponseEntity<Void> callbackDiscord(@RequestParam(required = false) String code,
                                                 @RequestParam String state,
                                                 @RequestParam(required = false) String iss,
                                                 @RequestParam(required = false) String error) {
        if (error != null) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(service.deny(PlatformProvider.DISCORD, state)).build();
        }
        if (!"https://discord.com".equals(iss)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_DISCORD_ISSUER",
                    "Discord 인증 응답의 발급자를 확인하지 못했습니다.");
        }
        if (code == null || code.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DISCORD_CALLBACK",
                    "Discord 인증 코드가 없습니다.");
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.complete(PlatformProvider.DISCORD, code, state)).build();
    }

    @GetMapping("/mattermost/authorize")
    public ResponseEntity<Void> authorizeMattermost(JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.begin(userId(authentication), PlatformProvider.MATTERMOST)).build();
    }

    @GetMapping("/mattermost/callback")
    public ResponseEntity<Void> callbackMattermost(@RequestParam(required = false) String code,
                                                   @RequestParam String state,
                                                   @RequestParam(required = false) String error) {
        if (error != null) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(service.deny(PlatformProvider.MATTERMOST, state)).build();
        }
        if (code == null || code.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MATTERMOST_CALLBACK",
                    "Mattermost 인증 코드가 없습니다.");
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(service.complete(PlatformProvider.MATTERMOST, code, state)).build();
    }

    @GetMapping
    public List<PlatformConnectionResponse> list(JwtAuthenticationToken authentication) {
        return service.list(userId(authentication)).stream().map(PlatformConnectionResponse::from).toList();
    }

    @DeleteMapping("/{connectionId}")
    public ResponseEntity<Void> disconnect(JwtAuthenticationToken authentication, @PathVariable Long connectionId) {
        service.disconnect(userId(authentication), connectionId);
        return ResponseEntity.noContent().build();
    }

    private Long userId(JwtAuthenticationToken authentication) {
        try {
            return Long.valueOf(authentication.getToken().getSubject());
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN", "Access Token의 사용자 식별자가 올바르지 않습니다.");
        }
    }

    private PlatformProvider provider(String value) {
        try {
            return PlatformProvider.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PLATFORM_PROVIDER", "지원하지 않는 플랫폼입니다.");
        }
    }
}
