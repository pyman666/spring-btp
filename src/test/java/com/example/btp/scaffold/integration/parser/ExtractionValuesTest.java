package com.example.btp.scaffold.integration.parser;

import com.example.btp.scaffold.business.model.ExtractionResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExtractionValuesTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void mapsDocumentAiHeaderFieldsIntoNeutralResult() throws Exception {
        JsonNode root = objectMapper.readTree("""
                {
                  "status": "DONE",
                  "extraction": {
                    "headerFields": [
                      {"name": "documentNumber", "value": "INV-42"},
                      {"name": "supplierName", "value": "Acme Supplies"},
                      {"name": "documentDate", "value": "15.03.2026"},
                      {"name": "totalAmount", "value": "1.234,50"},
                      {"name": "currency", "value": "EUR"},
                      {"name": "documentType", "value": "INVOICE"},
                      {"name": "summary", "value": "Office supplies"}
                    ],
                    "lineItems": [
                      [
                        {"name": "description", "value": "Paper"},
                        {"name": "amount", "value": "10"}
                      ]
                    ]
                  }
                }
                """);

        Map<String, Object> fields = ExtractionValues.documentAiHeaderFields(root);
        List<Map<String, Object>> lineItems = ExtractionValues.documentAiLineItems(root);
        ExtractionResult result = ExtractionValues.toResult("document-ai", fields, Map.of("lineItems", lineItems));

        assertThat(result.parserProvider()).isEqualTo("document-ai");
        assertThat(result.documentNumber()).isEqualTo("INV-42");
        assertThat(result.documentType()).isEqualTo("INVOICE");
        assertThat(result.supplierName()).isEqualTo("Acme Supplies");
        assertThat(result.documentDate()).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(result.totalAmount()).isEqualByComparingTo(new BigDecimal("1234.50"));
        assertThat(result.currency()).isEqualTo("EUR");
        assertThat(result.summary()).isEqualTo("Office supplies");
        assertThat(lineItems).containsExactly(Map.of("description", "Paper", "amount", "10"));
    }

    @Test
    void handlesNullValuesInHeaderFieldArray() throws Exception {
        JsonNode root = objectMapper.readTree("""
                {
                  "extraction": {
                    "headerFields": [
                      {"name": "documentNumber", "value": "INV-7", "rawValue": null},
                      {"name": "supplierName", "value": null, "rawValue": "Fallback Vendor"}
                    ]
                  }
                }
                """);

        Map<String, Object> fields = ExtractionValues.documentAiHeaderFields(root);
        ExtractionResult result = ExtractionValues.toResult("document-ai", fields, Map.of());

        assertThat(result.documentNumber()).isEqualTo("INV-7");
        assertThat(result.supplierName()).isEqualTo("Fallback Vendor");
        assertThat(result.totalAmount()).isNull();
    }

    @Test
    void parsesDifferentAmountAndDateNotations() throws Exception {
        JsonNode root = objectMapper.readTree("""
                {
                  "extraction": {
                    "headerFields": [
                      {"name": "documentDate", "value": "2026-04-02T10:15:30"},
                      {"name": "amount", "value": "1,234.56"}
                    ]
                  }
                }
                """);

        ExtractionResult dotDecimal = ExtractionValues.toResult("ai-core",
                ExtractionValues.documentAiHeaderFields(root), Map.of());
        assertThat(dotDecimal.totalAmount()).isEqualByComparingTo(new BigDecimal("1234.56"));
        assertThat(dotDecimal.documentDate()).isEqualTo(LocalDate.of(2026, 4, 2));

        JsonNode commaDecimal = objectMapper.readTree("""
                {"extraction": {"headerFields": [{"name": "totalAmount", "value": "1 234,56 EUR"}]}}
                """);
        ExtractionResult second = ExtractionValues.toResult("document-ai",
                ExtractionValues.documentAiHeaderFields(commaDecimal), Map.of());
        assertThat(second.totalAmount()).isEqualByComparingTo(new BigDecimal("1234.56"));
    }
}
