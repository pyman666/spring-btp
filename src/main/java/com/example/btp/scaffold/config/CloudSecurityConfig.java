package com.example.btp.scaffold.config;

import com.sap.cloud.security.spring.config.IdentityServicesPropertySourceFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * XSUAA / IAS resource-server setup. The SAP starter maps the {@code xsuaa} binding from
 * {@code VCAP_SERVICES} into {@code sap.security.services.*} properties and auto-configures
 * a hybrid {@code JwtDecoder}; the converter below maps token scopes to authorities.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
@Profile("!local")
@PropertySource(factory = IdentityServicesPropertySourceFactory.class, ignoreResourceNotFound = true, value = {""})
@RequiredArgsConstructor
public class CloudSecurityConfig {

    private final Environment environment;

    @Bean
    public SecurityFilterChain cloudSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(registry -> registry
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/actuator/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                        .hasAuthority("DocumentAdmin")
                        .requestMatchers("/api/job-scheduler/**")
                        .hasAnyAuthority("DocumentWrite", "JobScheduler", "DocumentAdmin")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt
                        .jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .build();
    }

    private Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(this::extractAuthorities);
        return converter;
    }

    /**
     * Maps XSUAA scopes such as {@code my-app!t123.DocumentRead} to authority {@code DocumentRead}
     * and also exposes IAS {@code groups} claims.
     */
    private Collection<GrantedAuthority> extractAuthorities(Jwt jwt) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        List<String> scopes = new ArrayList<>();
        List<String> scopeList = jwt.getClaimAsStringList("scope");
        if (scopeList != null) {
            scopes.addAll(scopeList);
        } else {
            String scopeValue = jwt.getClaimAsString("scope");
            if (scopeValue != null && !scopeValue.isBlank()) {
                scopes.addAll(List.of(scopeValue.trim().split("\\s+")));
            }
        }
        List<String> scp = jwt.getClaimAsStringList("scp");
        if (scp != null) {
            scopes.addAll(scp);
        }
        String xsappname = environment.getProperty("sap.security.services.xsuaa.xsappname", "");
        for (String scope : scopes) {
            authorities.add(new SimpleGrantedAuthority(scopeAuthority(scope, xsappname)));
        }
        List<String> groups = jwt.getClaimAsStringList("groups");
        if (groups != null) {
            groups.forEach(group -> authorities.add(new SimpleGrantedAuthority(group.replace("IASAUTHZ_", ""))));
        }
        return authorities;
    }

    private static String scopeAuthority(String scope, String xsappname) {
        if (xsappname != null && !xsappname.isBlank() && scope.startsWith(xsappname + ".")) {
            return scope.substring(xsappname.length() + 1);
        }
        int lastDot = scope.lastIndexOf('.');
        return lastDot >= 0 ? scope.substring(lastDot + 1) : scope;
    }
}
