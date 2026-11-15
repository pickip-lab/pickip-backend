package com.pickip.platform.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

public final class OptionalProviderConfiguration {
    private OptionalProviderConfiguration() {}

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "pickip.platform.discord", name = "enabled", havingValue = "true")
    @EnableConfigurationProperties({DiscordProperties.class, DiscordCaptureProperties.class,
            DiscordGatewayRetryProperties.class})
    static class Discord {}

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "pickip.platform.mattermost", name = "enabled", havingValue = "true")
    @EnableConfigurationProperties({MattermostProperties.class, MattermostCaptureProperties.class})
    static class Mattermost {}
}
