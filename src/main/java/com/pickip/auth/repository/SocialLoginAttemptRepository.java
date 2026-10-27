package com.pickip.auth.repository;

import com.pickip.auth.domain.SocialLoginAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SocialLoginAttemptRepository extends JpaRepository<SocialLoginAttempt, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from SocialLoginAttempt attempt where attempt.stateHash = :stateHash")
    Optional<SocialLoginAttempt> findByStateHashForUpdate(@Param("stateHash") String stateHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from SocialLoginAttempt attempt where attempt.exchangeCodeHash = :exchangeCodeHash")
    Optional<SocialLoginAttempt> findByExchangeCodeHashForUpdate(@Param("exchangeCodeHash") String exchangeCodeHash);
}
