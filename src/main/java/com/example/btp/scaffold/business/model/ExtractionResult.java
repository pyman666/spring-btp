package com.example.btp.scaffold.business.model;

import com.example.btp.scaffold.business.entity.DocumentRecordEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * Provider-neutral extraction result. Document AI and AI Core parsers both map into this shape.
 */
public record ExtractionResult(
        String parserProvider,
        String documentNumber,
        String documentType,
        String supplierName,
        LocalDate documentDate,
        BigDecimal totalAmount,
        String currency,
        String summary,
        Map<String, Object> raw) {

    public ExtractionResult {
        raw = raw == null ? Map.of() : raw;
    }

    /** Rebuilds the extraction view from a persisted record, used when a retry resumes after parsing. */
    public static ExtractionResult from(DocumentRecordEntity entity) {
        return new ExtractionResult(
                entity.getParserProvider(),
                entity.getDocumentNumber(),
                entity.getDocumentType(),
                entity.getSupplierName(),
                entity.getDocumentDate(),
                entity.getTotalAmount(),
                entity.getCurrency(),
                entity.getSummary(),
                Map.of());
    }
}
