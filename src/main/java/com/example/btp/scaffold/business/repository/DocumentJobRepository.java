package com.example.btp.scaffold.business.repository;

import com.example.btp.scaffold.business.entity.DocumentJobEntity;
import com.example.btp.scaffold.business.entity.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface DocumentJobRepository
        extends JpaRepository<DocumentJobEntity, Long>, JpaSpecificationExecutor<DocumentJobEntity> {

    /** One job per source document (enforced by a unique constraint); triggers are idempotent. */
    Optional<DocumentJobEntity> findBySourceDocumentId(String sourceDocumentId);

    /**
     * Atomically moves a FAILED job back to PENDING. The status predicate is part of the UPDATE
     * so two concurrent retries (network replay, double click) can never both start a worker.
     *
     * @return number of updated rows (1 = this request won, 0 = not FAILED / already claimed)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update DocumentJobEntity j
               set j.status = :pending,
                   j.errorMessage = null,
                   j.finishedAt = null,
                   j.updatedAt = :now
             where j.id = :id
               and j.status = :failed
            """)
    int resetFailedToPending(@Param("id") Long id,
                             @Param("failed") JobStatus failed,
                             @Param("pending") JobStatus pending,
                             @Param("now") Instant now);
}
