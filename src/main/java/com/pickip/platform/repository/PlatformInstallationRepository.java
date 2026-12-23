package com.pickip.platform.repository;

import com.pickip.platform.domain.PlatformInstallation;
import com.pickip.platform.domain.PlatformProvider;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.Collection;
import java.util.List;

public interface PlatformInstallationRepository extends JpaRepository<PlatformInstallation, Long> {
    Optional<PlatformInstallation> findByProviderAndExternalWorkspaceId(
            PlatformProvider provider, String externalWorkspaceId);

    List<PlatformInstallation> findAllByProviderAndExternalWorkspaceIdIn(
            PlatformProvider provider, Collection<String> externalWorkspaceIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select installation from PlatformInstallation installation where installation.provider = :provider and installation.externalWorkspaceId = :workspaceId")
    Optional<PlatformInstallation> findForUpdate(@Param("provider") PlatformProvider provider,
                                                 @Param("workspaceId") String workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select installation from PlatformInstallation installation where installation.id = :id")
    Optional<PlatformInstallation> findByIdForUpdate(@Param("id") Long id);
}
