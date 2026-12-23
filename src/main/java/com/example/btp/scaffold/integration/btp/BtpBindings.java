package com.example.btp.scaffold.integration.btp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Parses {@code VCAP_SERVICES} once and resolves service bindings by instance name or label.
 * <p>
 * Never assume index {@code [0]}: a subaccount can bind multiple instances of the same service.
 */
@Component
@Profile("!local")
public class BtpBindings {

    private static final Logger log = LoggerFactory.getLogger(BtpBindings.class);

    private final List<ServiceBinding> allBindings;
    private final Map<String, List<ServiceBinding>> byLabel;

    public BtpBindings(ObjectMapper objectMapper) {
        this(parse(System.getenv("VCAP_SERVICES"), objectMapper));
    }

    public BtpBindings(List<ServiceBinding> bindings) {
        this.allBindings = List.copyOf(bindings);
        Map<String, List<ServiceBinding>> grouped = new LinkedHashMap<>();
        for (ServiceBinding binding : bindings) {
            grouped.computeIfAbsent(binding.label().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(binding);
        }
        grouped.replaceAll((k, v) -> List.copyOf(v));
        this.byLabel = Map.copyOf(grouped);
    }

    public static List<ServiceBinding> parse(String vcapServicesJson, ObjectMapper objectMapper) {
        if (vcapServicesJson == null || vcapServicesJson.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(vcapServicesJson);
            if (root.has("VCAP_SERVICES")) {
                root = root.get("VCAP_SERVICES");
            }
            List<ServiceBinding> result = new ArrayList<>();
            root.fields().forEachRemaining(labelEntry -> {
                String labelKey = labelEntry.getKey();
                JsonNode instances = labelEntry.getValue();
                if (!instances.isArray()) {
                    return;
                }
                for (JsonNode instance : instances) {
                    String label = instance.path("label").asText(labelKey);
                    String name = instance.path("name").asText("");
                    String plan = instance.path("plan").asText("");
                    List<String> tags = new ArrayList<>();
                    instance.path("tags").forEach(tag -> tags.add(tag.asText()));
                    @SuppressWarnings("unchecked")
                    Map<String, Object> credentials = objectMapper.convertValue(
                            instance.path("credentials"), LinkedHashMap.class);
                    result.add(new ServiceBinding(label, name, plan, tags, credentials));
                }
            });
            return List.copyOf(result);
        } catch (Exception e) {
            log.warn("Unable to parse VCAP_SERVICES: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Resolves a binding. When {@code instanceName} is set it wins over label matching.
     */
    public Optional<ServiceBinding> find(String instanceName, String... labels) {
        if (instanceName != null && !instanceName.isBlank()) {
            return allBindings.stream()
                    .filter(b -> instanceName.equals(b.name()))
                    .findFirst();
        }
        for (String label : labels) {
            List<ServiceBinding> candidates = byLabel.get(label.toLowerCase(Locale.ROOT));
            if (candidates != null && !candidates.isEmpty()) {
                if (candidates.size() > 1) {
                    log.warn("Multiple bindings found for label '{}'; binding '{}' is used. Configure an instance name to disambiguate.",
                            label, candidates.getFirst().name());
                }
                return Optional.of(candidates.getFirst());
            }
        }
        return Optional.empty();
    }

    public List<ServiceBinding> all() {
        return allBindings;
    }
}
