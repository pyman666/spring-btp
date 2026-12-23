package com.example.btp.scaffold.business.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ScheduleRegistrationRequest(
        @NotBlank @Size(max = 128) String jobId,
        @NotBlank @Size(max = 255) String name,
        @Size(max = 1000) String description,
        @NotBlank @Size(max = 128) String cron,
        @Size(max = 64) String timezone,
        Boolean active,
        @Size(max = 512) String callbackUrl) {
}
