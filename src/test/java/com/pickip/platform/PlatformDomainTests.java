package com.pickip.platform;

import com.pickip.platform.config.PlatformProperties;
import com.pickip.platform.domain.*;
import com.pickip.platform.oauth.PlatformOAuthClient;
import com.pickip.platform.oauth.PlatformOAuthClientRegistry;
import com.pickip.platform.service.CredentialCipher;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformDomainTests {
    private final Instant now = Instant.parse("2026-11-07T00:00:00Z");

    @Test
    void stateExpiresAndCanBeConsumedOnlyOnce() {
        PlatformConnectionAttempt attempt = new PlatformConnectionAttempt(1L, PlatformProvider.SLACK,
                "hash", now.plus(Duration.ofMinutes(10)), now, "pickip://callback");
        assertThat(attempt.canConsumeAt(now)).isTrue();
        assertThat(attempt.canConsumeAt(now.plus(Duration.ofMinutes(10)))).isFalse();
        attempt.consume(now);
        assertThat(attempt.canConsumeAt(now)).isFalse();
    }

    @Test
    void credentialIsEncryptedWithFreshNonceAndTamperingIsRejected() {
        CredentialCipher cipher = new CredentialCipher(new PlatformProperties(Duration.ofMinutes(10),
                "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "pickip://callback", "http://localhost:5173/connections/callback"));
        String first = cipher.encrypt("xoxb-secret");
        String second = cipher.encrypt("xoxb-secret");
        assertThat(first).isNotEqualTo(second).doesNotContain("xoxb-secret");
        assertThat(cipher.decrypt(first)).isEqualTo("xoxb-secret");
        byte[] tampered = java.util.Base64.getDecoder().decode(first);
        tampered[tampered.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(java.util.Base64.getEncoder().encodeToString(tampered)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void installationOwnsCredentialAndConnectionOwnsUserState() {
        PlatformConnection connection = new PlatformConnection(1L, PlatformProvider.SLACK,
                new ConnectedWorkspace("T1", "Team", "U1", "secret"), 10L, now);
        PlatformInstallation installation = new PlatformInstallation(PlatformProvider.SLACK,
                new ConnectedWorkspace("T1", "Team", "U1", "secret"), "encrypted", now);
        connection.disconnect(now.plusSeconds(10));
        assertThat(connection.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
        assertThat(connection.getDisconnectedAt()).isNotNull();
        assertThat(installation.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
        installation.deactivate(now.plusSeconds(10));
        assertThat(installation.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
        connection.reconnect(new ConnectedWorkspace("T1", "Renamed", "U2", "new"), 10L,
                now.plusSeconds(20));
        assertThat(connection.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
        assertThat(connection.getExternalUserId()).isEqualTo("U2");
        assertThat(connection.getDisconnectedAt()).isNull();
    }

    @Test
    void registryRejectsDuplicateProviderAtStartup() {
        PlatformOAuthClient client = new PlatformOAuthClient() {
            public PlatformProvider provider() { return PlatformProvider.SLACK; }
            public URI buildAuthorizationUri(String state) { return URI.create("https://example.com"); }
            public ConnectedWorkspace exchange(String code) { throw new UnsupportedOperationException(); }
        };
        assertThatThrownBy(() -> new PlatformOAuthClientRegistry(List.of(client, client)))
                .isInstanceOf(IllegalStateException.class);
    }
}
