package com.pickip.platform.repository;

import com.pickip.platform.domain.PlatformConnection;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.platform.domain.ConnectionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PlatformConnectionRepository extends JpaRepository<PlatformConnection, Long> {
    List<PlatformConnection> findAllByUserIdOrderByIdDesc(Long userId);
    Optional<PlatformConnection> findByIdAndUserId(Long id, Long userId);
    Optional<PlatformConnection> findByUserIdAndProviderAndExternalWorkspaceId(
            Long userId, PlatformProvider provider, String externalWorkspaceId);
    Optional<PlatformConnection> findByProviderAndExternalWorkspaceIdAndExternalUserIdAndStatusIn(
            PlatformProvider provider, String externalWorkspaceId, String externalUserId,
            Collection<ConnectionStatus> statuses);
    List<PlatformConnection> findAllByInstallationId(Long installationId);
    long countByInstallationIdAndStatusIn(
            Long installationId, Collection<ConnectionStatus> statuses);
}
