package com.example.btp.scaffold.business.model;

import com.example.btp.scaffold.business.entity.JobStatus;

import java.time.Instant;

public record DocumentJobView(
        Long id,
        String sourceDocumentId,
        String fileName,
        String contentType,
        String notifyEmail,
        JobStatus status,
        String storeKey,
        Long recordId,
        String archiveUrl,
        Integer attempts,
        Boolean notified,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt,
        Instant startedAt,
        Instant finishedAt) {

    public static DocumentJobView from(com.example.btp.scaffold.business.entity.DocumentJobEntity entity) {
        return new DocumentJobView(
                entity.getId(),
                entity.getSourceDocumentId(),
                entity.getFileName(),
                entity.getContentType(),
                entity.getNotifyEmail(),
                entity.getStatus(),
                entity.getStoreKey(),
                entity.getRecordId(),
                entity.getArchiveUrl(),
                entity.getAttempts(),
                entity.getNotified(),
                entity.getErrorMessage(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getStartedAt(),
                entity.getFinishedAt());
    }
}
