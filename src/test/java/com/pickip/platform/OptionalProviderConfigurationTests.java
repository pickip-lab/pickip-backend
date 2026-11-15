package com.pickip.platform;

import com.pickip.TestcontainersConfiguration;
import com.pickip.platform.config.DiscordProperties;
import com.pickip.platform.config.MattermostProperties;
import com.pickip.platform.oauth.discord.DiscordOAuthClient;
import com.pickip.platform.oauth.mattermost.MattermostOAuthClient;
import com.pickip.platform.oauth.slack.SlackOAuthClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "pickip.platform.discord.enabled=false",
        "pickip.platform.mattermost.enabled=false",
        "pickip.platform.discord.client-id=",
        "pickip.platform.mattermost.server-url="
})
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OptionalProviderConfigurationTests {
    @Autowired ApplicationContext context;

    @Test
    void startsWithSlackWithoutDisabledProviderCredentials() {
        assertThat(context.getBeansOfType(SlackOAuthClient.class)).hasSize(1);
        assertThat(context.getBeansOfType(DiscordProperties.class)).isEmpty();
        assertThat(context.getBeansOfType(MattermostProperties.class)).isEmpty();
        assertThat(context.getBeansOfType(DiscordOAuthClient.class)).isEmpty();
        assertThat(context.getBeansOfType(MattermostOAuthClient.class)).isEmpty();
    }
}
