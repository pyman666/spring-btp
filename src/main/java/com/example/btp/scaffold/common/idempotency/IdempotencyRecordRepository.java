package com.example.btp.scaffold.common.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecordEntity, String> {

    @Transactional
    long deleteByCreatedAtBefore(Instant cutoff);
}
