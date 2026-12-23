package com.example.btp.scaffold.integration.jobscheduler;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.OAuthTokenClient;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registers/updates a job in the SAP Job Scheduling Service. The job definition calls the
 * application's action endpoint on a cron schedule; the endpoint itself is secured by XSUAA.
 */
@Slf4j
@Component
@Profile("!local")
public class JobSchedulerRestClient implements JobSchedulerClient {

    private final BtpBindings bindings;
    private final BtpProperties properties;
    private final OAuthTokenClient tokenClient;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public JobSchedulerRestClient(BtpBindings bindings,
                                  BtpProperties properties,
                                  OAuthTokenClient tokenClient,
                                  ObjectMapper objectMapper,
                                  RestClient.Builder restClientBuilder) {
        this.bindings = bindings;
        this.properties = properties;
        this.tokenClient = tokenClient;
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder.build();
    }

    @Override
    public void register(ScheduledJobDefinition definition) {
        if (definition.callbackUrl() == null || definition.callbackUrl().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Job callback URL is required (configure btp.job-scheduler.callback-base-url)");
        }
        ServiceBinding binding = bindings.find(properties.getServices().getJobSchedulerInstanceName(),
                        "jobscheduler", "job-scheduler")
                .orElseThrow(() -> new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "No jobscheduler binding found in VCAP_SERVICES"));
        String baseUrl = CredentialUtils.text(binding.credentials(), "url", "api_url");
        if (baseUrl == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Job scheduler binding '" + binding.name() + "' has no url");
        }
        String endpoint = CredentialUtils.joinUrl(baseUrl,
                "/scheduler/jobs/" + URLEncoder.encode(definition.jobId(), StandardCharsets.UTF_8));
        Map<String, Object> schedule = new LinkedHashMap<>();
        schedule.put("cron", definition.cron());
        schedule.put("timezone", definition.timezone());
        schedule.put("active", true);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", definition.name());
        payload.put("description", definition.description());
        payload.put("action", definition.callbackUrl());
        payload.put("active", definition.active());
        payload.put("httpMethod", "POST");
        payload.put("schedules", List.of(schedule));
        try {
            restClient.put()
                    .uri(endpoint)
                    .header("Authorization", "Bearer " + tokenClient.getToken(
                            CredentialUtils.oauthEndpoint(binding.credentials(), null)))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(payload))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Registered Job Scheduler job {} -> {}", definition.jobId(), definition.callbackUrl());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Job Scheduler registration failed for job {}", definition.jobId(), e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Job Scheduler registration failed: " + e.getMessage(), e);
        }
    }
}
