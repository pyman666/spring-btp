package com.example.btp.scaffold.business.model;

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
}
