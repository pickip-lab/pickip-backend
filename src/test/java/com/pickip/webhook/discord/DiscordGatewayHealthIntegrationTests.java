package com.pickip.webhook.discord;

import com.pickip.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DiscordGatewayHealthIntegrationTests {
    @Autowired MockMvc mvc;

    @Test
    void exposesGatewayDetailsOnlyToAuthenticatedRequest() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health/discordGateway"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health/discordGateway").with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.gateway").value("DISABLED"))
                .andExpect(jsonPath("$.details.retryPending").value(0));
    }
}
