package com.example.btp.scaffold.business.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Payload posted by the BTP Job Scheduler action endpoint. Unknown keys are tolerated so
 * the job definition can be extended without breaking a running schedule.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ScheduledTriggerRequest(String sourceDocumentId, String notifyEmail) {
}
