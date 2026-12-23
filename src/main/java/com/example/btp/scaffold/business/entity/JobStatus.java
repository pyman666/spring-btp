package com.example.btp.scaffold.business.entity;

/**
 * Lifecycle of one document processing job. Every transition is persisted so a failed
 * job can be diagnosed and retried without guessing where it stopped.
 */
public enum JobStatus {
    PENDING,
    FETCHING,
    SCANNING,
    STORING,
    PARSING,
    ARCHIVING,
    NOTIFYING,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
