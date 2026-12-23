package com.example.btp.scaffold.config;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import javax.sql.DataSource;
import java.util.Map;

/**
 * Binds the SAP HANA Schema service instance from {@code VCAP_SERVICES}.
 * HikariCP uses JDBC4 {@code Connection.isValid()} so no database-specific test query is needed.
 */
@Configuration
@Profile("!local")
public class CloudDataSourceConfig {

    @Bean(destroyMethod = "close")
    public DataSource dataSource(BtpProperties properties, BtpBindings bindings) {
        BtpProperties.DataSourceProperties pool = properties.getDatasource();
        ServiceBinding binding = bindings.find(pool.getHanaInstanceName(), "hana")
                .orElseThrow(() -> new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "No hana binding found in VCAP_SERVICES"));
        Map<String, Object> credentials = binding.credentials();
        String jdbcUrl = CredentialUtils.text(credentials, "url");
        String user = CredentialUtils.text(credentials, "user", "username");
        String password = credentials.get("password") == null ? null : credentials.get("password").toString();
        if (jdbcUrl == null || user == null || password == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "HANA binding '" + binding.name() + "' is missing url/user/password");
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("btp-hana");
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(user);
        config.setPassword(password);
        config.setDriverClassName("com.sap.db.jdbc.Driver");
        String schema = CredentialUtils.text(credentials, "schema");
        if (schema != null) {
            config.setSchema(schema);
        }
        config.setMaximumPoolSize(pool.getMaximumPoolSize());
        config.setMinimumIdle(pool.getMinimumIdle());
        config.setConnectionTimeout(pool.getConnectionTimeoutMillis());
        config.setIdleTimeout(pool.getIdleTimeoutMillis());
        config.setMaxLifetime(pool.getMaxLifetimeMillis());
        config.setLeakDetectionThreshold(pool.getLeakDetectionThresholdMillis());
        return new HikariDataSource(config);
    }
}
