package com.pickip.platform.repository;

import com.pickip.platform.domain.PlatformConnectionAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface PlatformConnectionAttemptRepository extends JpaRepository<PlatformConnectionAttempt, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from PlatformConnectionAttempt attempt where attempt.stateHash = :stateHash")
    Optional<PlatformConnectionAttempt> findByStateHashForUpdate(@Param("stateHash") String stateHash);
}
