package com.example.btp.scaffold.integration.btp;

import com.example.btp.scaffold.config.CloudBindingConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class BtpBindingsBeanTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(CloudBindingConfig.class);

    @Test
    void cloudBindingConfigCreatesBtpBindingsBean() {
        runner.run(context -> {
            assertThat(context.getStartupFailure()).isNull();
            assertThat(context.getBean(BtpBindings.class)).isNotNull();
        });
    }
}
