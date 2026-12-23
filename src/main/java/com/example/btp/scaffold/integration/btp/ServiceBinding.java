package com.example.btp.scaffold.integration.btp;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ServiceBinding(
        String label,
        String name,
        String plan,
        List<String> tags,
        Map<String, Object> credentials) {

    public ServiceBinding {
        tags = tags == null ? List.of() : List.copyOf(tags);
        credentials = credentials == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(credentials));
    }
}
