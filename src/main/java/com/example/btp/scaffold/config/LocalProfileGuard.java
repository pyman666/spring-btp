package com.example.btp.scaffold.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Refuses to start the local profile on BTP. A mistyped {@code SPRING_PROFILES_ACTIVE}
 * would otherwise silently enable the open local security chain and the in-memory stubs.
 */
@Component
@Profile("local")
public class LocalProfileGuard {

    @PostConstruct
    void verifyNotDeployed() {
        if (System.getenv("VCAP_APPLICATION") != null) {
            throw new IllegalStateException(
                    "VCAP_APPLICATION is set but the 'local' profile is active; set SPRING_PROFILES_ACTIVE=cloud");
        }
    }
}
