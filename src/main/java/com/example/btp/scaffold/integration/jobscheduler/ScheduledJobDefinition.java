package com.example.btp.scaffold.integration.jobscheduler;

public record ScheduledJobDefinition(
        String jobId,
        String name,
        String description,
        String cron,
        String timezone,
        boolean active,
        String callbackUrl) {
}
