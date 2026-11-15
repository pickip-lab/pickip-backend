package com.pickip.webhook.discord;

import com.pickip.platform.config.DiscordCaptureProperties;
import com.pickip.platform.config.DiscordProperties;
import jakarta.annotation.PreDestroy;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.requests.GatewayIntent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(prefix = "pickip.platform.discord", name = "enabled", havingValue = "true")
public class DiscordGatewayLifecycle {
    private final DiscordCaptureProperties capture;
    private final DiscordProperties discord;
    private final DiscordGatewayListener listener;
    private volatile JDA gateway;

    public DiscordGatewayLifecycle(DiscordCaptureProperties capture, DiscordProperties discord,
                                   DiscordGatewayListener listener) {
        this.capture = capture;
        this.discord = discord;
        this.listener = listener;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!capture.gatewayEnabled()) return;
        gateway = JDABuilder.createLight(discord.botToken(), GatewayIntent.GUILD_MESSAGE_REACTIONS)
                .addEventListeners(listener)
                .build();
    }

    @PreDestroy
    public void stop() {
        if (gateway != null) gateway.shutdown();
    }

    public String status() {
        if (!capture.gatewayEnabled()) return "DISABLED";
        JDA current = gateway;
        return current == null ? "STARTING" : current.getStatus().name();
    }
}
