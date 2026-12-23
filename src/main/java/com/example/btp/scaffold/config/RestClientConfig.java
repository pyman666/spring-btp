package com.example.btp.scaffold.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Shared {@link RestClient} for BTP REST integrations. Bounded connect/read timeouts keep a
 * hanging downstream from occupying an async worker forever.
 */
@Configuration
@RequiredArgsConstructor
public class RestClientConfig {

    private final BtpProperties properties;

    @Bean
    public RestClient restClient(RestClient.Builder builder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.getHttp().getConnectTimeout().toMillis());
        factory.setReadTimeout((int) properties.getHttp().getReadTimeout().toMillis());
        return builder.requestFactory(factory).build();
    }
}
