package com.example.btp.scaffold.integration.parser;

import com.example.btp.scaffold.business.model.ExtractionResult;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Maps the differing payloads of Document AI and AI Core into the common {@link ExtractionResult}.
 */
final class ExtractionValues {

    private static final DateTimeFormatter[] DATE_FORMATS = {
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd.MM.yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd")
    };

    private ExtractionValues() {
    }

    static ExtractionResult toResult(String provider, Map<String, Object> fields, Map<String, Object> raw) {
        String documentNumber = firstText(fields, "documentNumber", "document_number", "invoiceNumber",
                "invoice_number", "documentNo", "document_no", "purchaseOrder");
        String documentType = firstText(fields, "documentType", "document_type", "type");
        String supplierName = firstText(fields, "supplierName", "supplier_name", "vendorName", "vendor_name",
                "supplier", "vendor");
        LocalDate documentDate = parseDate(firstText(fields, "documentDate", "document_date", "invoiceDate",
                "postingDate", "date"));
        BigDecimal totalAmount = parseAmount(firstValue(fields, "totalAmount", "total_amount", "amount",
                "grossAmount", "netAmount", "total"));
        String currency = firstText(fields, "currency", "currencyCode", "currency_code", "curr");
        String summary = firstText(fields, "summary", "description", "notes");
        return new ExtractionResult(provider, documentNumber, documentType, supplierName, documentDate,
                totalAmount, currency, summary, raw == null ? Map.of() : raw);
    }

    static Map<String, Object> documentAiHeaderFields(JsonNode root) {
        Map<String, Object> fields = new LinkedHashMap<>();
        JsonNode extraction = root.path("extraction");
        JsonNode headerFields = extraction.path("headerFields");
        if (headerFields.isArray()) {
            for (JsonNode field : headerFields) {
                String name = field.path("name").asText("");
                if (name.isBlank()) {
                    name = field.path("label").asText("");
                }
                String value = field.path("value").asText("");
                if (value.isBlank()) {
                    value = field.path("rawValue").asText("");
                }
                if (!name.isBlank()) {
                    fields.put(name, value);
                }
            }
        } else if (headerFields.isObject()) {
            headerFields.fields().forEachRemaining(entry -> fields.put(entry.getKey(), unwrap(entry.getValue())));
        }
        return fields;
    }

    static List<Map<String, Object>> documentAiLineItems(JsonNode root) {
        List<Map<String, Object>> lineItems = new ArrayList<>();
        JsonNode items = root.path("extraction").path("lineItems");
        if (!items.isArray()) {
            return lineItems;
        }
        for (JsonNode row : items) {
            if (!row.isArray()) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            for (JsonNode field : row) {
                String name = field.path("name").asText("");
                if (!name.isBlank()) {
                    item.put(name, field.path("value").asText(field.path("rawValue").asText("")));
                }
            }
            lineItems.add(item);
        }
        return lineItems;
    }

    static Map<String, Object> flattenObject(JsonNode node) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(entry -> map.put(entry.getKey(), unwrap(entry.getValue())));
        }
        return map;
    }

    private static Object unwrap(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            if (node.has("value")) {
                return unwrap(node.get("value"));
            }
            if (node.has("rawValue")) {
                return unwrap(node.get("rawValue"));
            }
            if (node.size() == 1) {
                return unwrap(node.elements().next());
            }
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            node.forEach(child -> list.add(unwrap(child)));
            return list;
        }
        return node.isNumber() ? node.numberValue() : node.asText();
    }

    private static String firstText(Map<String, Object> fields, String... keys) {
        Object value = firstValue(fields, keys);
        return value == null ? null : value.toString().trim();
    }

    private static Object firstValue(Map<String, Object> fields, String... keys) {
        for (String key : keys) {
            Object direct = fields.get(key);
            if (direct != null && !direct.toString().isBlank()) {
                return direct;
            }
            for (Map.Entry<String, Object> entry : fields.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(key) && entry.getValue() != null
                        && !entry.getValue().toString().isBlank()) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String candidate = value.trim();
        if (candidate.length() >= 10 && candidate.charAt(4) == '-') {
            candidate = candidate.substring(0, 10);
        }
        for (DateTimeFormatter formatter : DATE_FORMATS) {
            try {
                return LocalDate.parse(candidate, formatter);
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }
        return null;
    }

    private static BigDecimal parseAmount(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        String text = value.toString().trim().replace(" ", "").replace("'", "");
        if (text.isEmpty()) {
            return null;
        }
        int lastDot = text.lastIndexOf('.');
        int lastComma = text.lastIndexOf(',');
        try {
            if (lastComma > lastDot) {
                text = text.replace(".", "").replace(',', '.');
            } else if (lastDot > lastComma) {
                text = text.replace(",", "");
            } else {
                text = text.replace(',', '.');
            }
            text = text.replaceAll("[^0-9+\\-.]", "");
            return text.isEmpty() ? null : new BigDecimal(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String normalizeProvider(String provider) {
        return provider == null ? "" : provider.toLowerCase(Locale.ROOT);
    }
}
