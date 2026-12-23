package com.example.btp.scaffold.common.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Durable idempotency ledger. The primary key is the client supplied key, so the database
 * (not an in-memory map or a pre-check) decides which of two concurrent replays wins. That
 * keeps duplicate protection correct across every Cloud Foundry application instance.
 */
@Entity
@Table(name = "IDEMPOTENCY_RECORD", indexes = {
        @Index(name = "IDX_IDEMPOTENCY_CREATED", columnList = "CREATED_AT")
})
@Getter
@Setter
@NoArgsConstructor
public class IdempotencyRecordEntity {

    @Id
    @Column(name = "IDEMPOTENCY_KEY", length = 128, nullable = false)
    private String key;

    @Column(name = "REQUEST_PATH", length = 255)
    private String requestPath;

    /** Business resource produced by the original request, for example a document job id. */
    @Column(name = "RESOURCE_ID")
    private Long resourceId;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    public IdempotencyRecordEntity(String key, String requestPath, Long resourceId) {
        this.key = key;
        this.requestPath = requestPath;
        this.resourceId = resourceId;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
