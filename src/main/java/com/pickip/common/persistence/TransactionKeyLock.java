package com.pickip.common.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Serializes creation for a natural key that does not have a database row yet. */
@Component
public class TransactionKeyLock {
    private final JdbcTemplate jdbc;

    public TransactionKeyLock(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void lock(String namespace, String key) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("트랜잭션 안에서만 자연 키 잠금을 사용할 수 있습니다.");
        }
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?), hashtext(?))",
                result -> { result.next(); return null; }, namespace, key);
    }
}
