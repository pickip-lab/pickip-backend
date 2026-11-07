package com.pickip.platform.repository;

import com.pickip.platform.domain.PlatformConnection;
import com.pickip.platform.domain.PlatformProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PlatformConnectionRepository extends JpaRepository<PlatformConnection, Long> {
    List<PlatformConnection> findAllByUserIdOrderByIdDesc(Long userId);
    Optional<PlatformConnection> findByIdAndUserId(Long id, Long userId);
    Optional<PlatformConnection> findByUserIdAndProviderAndExternalWorkspaceId(
            Long userId, PlatformProvider provider, String externalWorkspaceId);
    Optional<PlatformConnection> findByProviderAndExternalWorkspaceIdAndExternalUserIdAndStatus(
            PlatformProvider provider, String externalWorkspaceId, String externalUserId,
            com.pickip.platform.domain.ConnectionStatus status);
    long countByInstallationIdAndStatus(Long installationId, com.pickip.platform.domain.ConnectionStatus status);
}
