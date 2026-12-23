package com.example.btp.scaffold.business.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Parsed business document exposed to the frontend. One row per source document;
 * reprocessing upserts by {@code sourceDocumentId}.
 */
@Entity
@Table(name = "DOCUMENT_RECORD",
        uniqueConstraints = @UniqueConstraint(name = "UK_DOCUMENT_SOURCE", columnNames = "SOURCE_DOCUMENT_ID"),
        indexes = {
                @Index(name = "IDX_DOC_NUMBER", columnList = "DOCUMENT_NUMBER"),
                @Index(name = "IDX_DOC_DATE", columnList = "DOCUMENT_DATE")
        })
@Getter
@Setter
@NoArgsConstructor
public class DocumentRecordEntity {

    /** Pooled sequence for batch-friendly inserts; see {@code DocumentJobEntity#id}. */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "document_record_seq")
    @SequenceGenerator(name = "document_record_seq", sequenceName = "DOCUMENT_RECORD_SEQ", allocationSize = 100)
    private Long id;

    @Column(name = "SOURCE_DOCUMENT_ID", nullable = false, length = 128)
    private String sourceDocumentId;

    @Column(name = "FILE_NAME", length = 255)
    private String fileName;

    @Column(name = "CONTENT_TYPE", length = 128)
    private String contentType;

    @Column(name = "SIZE_BYTES")
    private Long sizeBytes;

    @Column(name = "STORE_KEY", length = 512)
    private String storeKey;

    @Column(name = "DOCUMENT_NUMBER", length = 128)
    private String documentNumber;

    @Column(name = "DOCUMENT_TYPE", length = 64)
    private String documentType;

    @Column(name = "SUPPLIER_NAME", length = 255)
    private String supplierName;

    @Column(name = "DOCUMENT_DATE")
    private LocalDate documentDate;

    @Column(name = "TOTAL_AMOUNT", precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "CURRENCY", length = 8)
    private String currency;

    @Lob
    @Column(name = "SUMMARY")
    private String summary;

    @Lob
    @Column(name = "RAW_JSON")
    private String rawJson;

    @Column(name = "PARSER_PROVIDER", length = 64)
    private String parserProvider;

    @Column(name = "ARCHIVE_URL", length = 2048)
    private String archiveUrl;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "UPDATED_AT", nullable = false)
    private Instant updatedAt;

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
