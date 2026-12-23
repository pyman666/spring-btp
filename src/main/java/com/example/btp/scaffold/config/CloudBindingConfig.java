package com.example.btp.scaffold.config;

import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Builds the {@link BtpBindings} bean from {@code VCAP_SERVICES}. A factory method keeps
 * {@code BtpBindings} a plain, testable class with a single constructor.
 */
@Configuration
@Profile("!local")
@RequiredArgsConstructor
public class CloudBindingConfig {

    private final ObjectMapper objectMapper;

    @Bean
    public BtpBindings btpBindings() {
        return new BtpBindings(BtpBindings.parse(System.getenv("VCAP_SERVICES"), objectMapper));
    }
}
