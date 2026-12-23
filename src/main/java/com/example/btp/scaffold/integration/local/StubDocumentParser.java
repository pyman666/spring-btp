package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.business.model.ExtractionResult;
import com.example.btp.scaffold.integration.parser.DocumentParser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;

public class StubDocumentParser implements DocumentParser {

    @Override
    public ExtractionResult parse(byte[] content, String fileName) {
        String base = (fileName == null ? "document" : fileName).replaceFirst("\\.[^.]+$", "");
        String documentNumber = "DOC-" + base.toUpperCase(Locale.ROOT);
        return new ExtractionResult(
                "local-stub",
                documentNumber,
                "INVOICE",
                "Demo Supplier",
                LocalDate.now(),
                new BigDecimal("1234.5000"),
                "EUR",
                "Parsed locally: " + fileName,
                Map.of(
                        "documentNumber", documentNumber,
                        "documentType", "INVOICE",
                        "supplierName", "Demo Supplier",
                        "totalAmount", "1234.5000",
                        "currency", "EUR",
                        "sizeBytes", content.length));
    }
}
