package com.example.btp.scaffold.business.service;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.business.model.ScheduleRegistrationRequest;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.jobscheduler.JobSchedulerClient;
import com.example.btp.scaffold.integration.jobscheduler.ScheduledJobDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobScheduleService {

    private final JobSchedulerClient jobSchedulerClient;
    private final BtpProperties properties;
    private final ObjectMapper objectMapper;

    public ScheduledJobDefinition register(ScheduleRegistrationRequest request) {
        String timezone = StringUtils.hasText(request.timezone())
                ? request.timezone() : properties.getJobScheduler().getTimeZone();
        String callbackUrl = StringUtils.hasText(request.callbackUrl())
                ? request.callbackUrl()
                : resolveDefaultCallbackUrl();
        if (!StringUtils.hasText(callbackUrl)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "callbackUrl is required (or configure btp.job-scheduler.callback-base-url)");
        }
        ScheduledJobDefinition definition = new ScheduledJobDefinition(
                request.jobId().trim(),
                request.name(),
                request.description(),
                request.cron(),
                timezone,
                request.active() == null || request.active(),
                callbackUrl);
        jobSchedulerClient.register(definition);
        return definition;
    }

    /**
     * Explicit property first; on Cloud Foundry {@code VCAP_APPLICATION.application_uris[0]}
     * gives the application route without any extra configuration.
     */
    private String resolveDefaultCallbackUrl() {
        String base = properties.getJobScheduler().getCallbackBaseUrl();
        if (!StringUtils.hasText(base)) {
            base = applicationUriFromVcap();
        }
        if (!StringUtils.hasText(base)) {
            return "";
        }
        return CredentialUtils.joinUrl(base, "/api/job-scheduler/trigger");
    }

    private String applicationUriFromVcap() {
        String raw = System.getenv("VCAP_APPLICATION");
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode uris = root.path("application_uris");
            if (uris.isArray() && !uris.isEmpty()) {
                String uri = uris.get(0).asText("");
                return StringUtils.hasText(uri) ? "https://" + uri : "";
            }
        } catch (Exception e) {
            log.warn("Unable to read application_uris from VCAP_APPLICATION: {}", e.getMessage());
        }
        return "";
    }
}
