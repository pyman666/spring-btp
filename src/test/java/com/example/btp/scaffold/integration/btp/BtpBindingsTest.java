package com.example.btp.scaffold.integration.btp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BtpBindingsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String VCAP = """
            {
              "objectstore": [
                {"label": "objectstore", "name": "store-a", "plan": "s3-standard", "tags": ["s3"], "credentials": {"bucket": "a"}},
                {"label": "objectstore", "name": "store-b", "plan": "s3-standard", "credentials": {"bucket": "b"}}
              ],
              "hana": [
                {"label": "hana", "name": "db", "plan": "schema", "credentials": {"url": "jdbc:sap://db.example:443"}}
              ]
            }
            """;

    @Test
    void resolvesByExplicitInstanceNameFirst() {
        BtpBindings bindings = new BtpBindings(BtpBindings.parse(VCAP, objectMapper));

        assertThat(bindings.find("store-b", "objectstore"))
                .map(ServiceBinding::name)
                .contains("store-b");
        assertThat(bindings.find("does-not-exist", "objectstore")).isEmpty();
    }

    @Test
    void fallsBackToLabelAndThenAlternateLabels() {
        BtpBindings bindings = new BtpBindings(BtpBindings.parse(VCAP, objectMapper));

        assertThat(bindings.find("", "objectstore"))
                .map(ServiceBinding::name)
                .contains("store-a");
        assertThat(bindings.find(null, "missing", "hana"))
                .map(ServiceBinding::credentials)
                .contains(Map.of("url", "jdbc:sap://db.example:443"));
    }

    @Test
    void acceptsWrapperObjectAndTracksBindingMetadata() {
        String wrapped = "{\"VCAP_SERVICES\": " + VCAP + "}";
        BtpBindings bindings = new BtpBindings(BtpBindings.parse(wrapped, objectMapper));

        assertThat(bindings.all()).hasSize(3);
        ServiceBinding first = bindings.find("store-a", "objectstore").orElseThrow();
        assertThat(first.label()).isEqualTo("objectstore");
        assertThat(first.plan()).isEqualTo("s3-standard");
        assertThat(first.tags()).containsExactly("s3");
    }

    @Test
    void toleratesMissingOrMalformedInput() {
        assertThat(BtpBindings.parse(null, objectMapper)).isEmpty();
        assertThat(BtpBindings.parse("  ", objectMapper)).isEmpty();
        assertThat(BtpBindings.parse("not-json", objectMapper)).isEmpty();
        assertThat(new BtpBindings(BtpBindings.parse("{}", objectMapper)).all()).isEmpty();
    }
}
