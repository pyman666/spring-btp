package com.example.btp.scaffold.business.model;

import com.example.btp.scaffold.business.entity.DocumentRecordEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record DocumentRecordView(
        Long id,
        String sourceDocumentId,
        String fileName,
        String contentType,
        Long sizeBytes,
        String storeKey,
        String documentNumber,
        String documentType,
        String supplierName,
        LocalDate documentDate,
        BigDecimal totalAmount,
        String currency,
        String summary,
        String parserProvider,
        String archiveUrl,
        Instant createdAt,
        Instant updatedAt) {

    public static DocumentRecordView from(DocumentRecordEntity entity) {
        return new DocumentRecordView(
                entity.getId(),
                entity.getSourceDocumentId(),
                entity.getFileName(),
                entity.getContentType(),
                entity.getSizeBytes(),
                entity.getStoreKey(),
                entity.getDocumentNumber(),
                entity.getDocumentType(),
                entity.getSupplierName(),
                entity.getDocumentDate(),
                entity.getTotalAmount(),
                entity.getCurrency(),
                entity.getSummary(),
                entity.getParserProvider(),
                entity.getArchiveUrl(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
