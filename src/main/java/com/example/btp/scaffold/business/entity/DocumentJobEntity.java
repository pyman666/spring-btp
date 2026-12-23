package com.example.btp.scaffold.business.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "DOCUMENT_JOB",
        uniqueConstraints = @UniqueConstraint(name = "UK_DOC_JOB_SOURCE", columnNames = "SOURCE_DOCUMENT_ID"),
        indexes = {
                @Index(name = "IDX_DOC_JOB_STATUS", columnList = "STATUS"),
                @Index(name = "IDX_DOC_JOB_CREATED", columnList = "CREATED_AT")
        })
@Getter
@Setter
@NoArgsConstructor
public class DocumentJobEntity {

    /**
     * Pooled sequence instead of IDENTITY: Hibernate reserves blocks of ids in memory, which
     * keeps JDBC INSERT batching effective ({@code hibernate.jdbc.batch_size}). IDENTITY forces
     * one round trip per row to read the generated key and disables batch inserts.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "document_job_seq")
    @SequenceGenerator(name = "document_job_seq", sequenceName = "DOCUMENT_JOB_SEQ", allocationSize = 100)
    private Long id;

    @Column(name = "SOURCE_DOCUMENT_ID", nullable = false, length = 128)
    private String sourceDocumentId;

    @Column(name = "FILE_NAME", length = 255)
    private String fileName;

    @Column(name = "CONTENT_TYPE", length = 128)
    private String contentType;

    @Column(name = "NOTIFY_EMAIL", length = 320)
    private String notifyEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 32)
    private JobStatus status = JobStatus.PENDING;

    @Column(name = "STORE_KEY", length = 512)
    private String storeKey;

    @Column(name = "RECORD_ID")
    private Long recordId;

    @Column(name = "ERROR_MESSAGE", length = 2000)
    private String errorMessage;

    @Column(name = "ARCHIVE_URL", length = 2048)
    private String archiveUrl;

    @Column(name = "ATTEMPTS", nullable = false)
    private Integer attempts = 0;

    @Column(name = "NOTIFIED", nullable = false)
    private Boolean notified = false;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "UPDATED_AT", nullable = false)
    private Instant updatedAt;

    @Column(name = "STARTED_AT")
    private Instant startedAt;

    @Column(name = "FINISHED_AT")
    private Instant finishedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
