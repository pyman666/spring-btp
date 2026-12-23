package com.example.btp.scaffold.business.service;

import com.example.btp.scaffold.business.entity.DocumentJobEntity;
import com.example.btp.scaffold.business.entity.JobStatus;
import com.example.btp.scaffold.business.model.DocumentJobView;
import com.example.btp.scaffold.business.model.ScheduledTriggerRequest;
import com.example.btp.scaffold.business.model.TriggerDocumentRequest;
import com.example.btp.scaffold.business.repository.DocumentJobRepository;
import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.common.idempotency.IdempotencyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentJobService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final DocumentJobRepository jobRepository;
    private final DocumentPipelineService pipelineService;
    private final IdempotencyService idempotencyService;
    private final TransactionTemplate transactionTemplate;

    public DocumentJobView trigger(TriggerDocumentRequest request) {
        return trigger(request, null);
    }

    /**
     * Creates a job and enqueues it asynchronously. Replays are harmless at two layers:
     * <ol>
     *   <li>{@code sourceDocumentId} is a natural key with a unique database constraint, so a
     *       retried or re-delivered trigger resolves to the same job (a FAILED job is returned
     *       as-is; call {@code retry} to rerun it).</li>
     *   <li>An optional {@code Idempotency-Key} header makes the entire request replay-safe. The
     *       key-to-job mapping is stored in the database, so concurrent replays on different
     *       Cloud Foundry instances still resolve to one job.</li>
     * </ol>
     * Deliberately not {@code @Transactional} on the method: the row must be committed before
     * the async worker starts, otherwise the worker can miss it (async + transaction race).
     */
    public DocumentJobView trigger(TriggerDocumentRequest request, String idempotencyKey) {
        return trigger(request, idempotencyKey, "/api/jobs");
    }

    /**
     * Callback entry point for the BTP Job Scheduling Service. Without a body it uses the UTC
     * day as a natural idempotency key, so a scheduler redelivery the same day returns the same
     * job. No {@code @Transactional}: the job must commit before the async worker starts.
     */
    public DocumentJobView triggerScheduled(ScheduledTriggerRequest request, String idempotencyKey) {
        String defaultSourceId = "scheduled-" + LocalDate.now(ZoneOffset.UTC).format(DAY);
        String sourceDocumentId = request != null && StringUtils.hasText(request.sourceDocumentId())
                ? request.sourceDocumentId().trim() : defaultSourceId;
        String notifyEmail = request == null ? null : request.notifyEmail();
        return trigger(new TriggerDocumentRequest(sourceDocumentId, null, notifyEmail),
                idempotencyKey, "/api/job-scheduler/trigger");
    }

    private DocumentJobView trigger(TriggerDocumentRequest request, String idempotencyKey, String requestPath) {
        String key = idempotencyService.normalizeKey(idempotencyKey);
        if (key != null) {
            Optional<Long> mappedJobId = idempotencyService.findResourceId(key);
            if (mappedJobId.isPresent()) {
                log.info("Idempotency-Key '{}' already maps to job {}; returning the existing job", key,
                        mappedJobId.get());
                return get(mappedJobId.get());
            }
        }

        String sourceDocumentId = request.sourceDocumentId().trim();
        Optional<DocumentJobEntity> existing = jobRepository.findBySourceDocumentId(sourceDocumentId);
        if (existing.isPresent()) {
            if (key != null && !idempotencyService.claim(key, requestPath, existing.get().getId())) {
                return claimedJob(key);
            }
            return DocumentJobView.from(existing.get());
        }

        CreatedJob created;
        try {
            created = transactionTemplate.execute(status -> {
                DocumentJobEntity job = new DocumentJobEntity();
                job.setSourceDocumentId(sourceDocumentId);
                job.setFileName(request.fileName());
                job.setNotifyEmail(request.notifyEmail());
                job.setStatus(JobStatus.PENDING);
                DocumentJobEntity saved = jobRepository.saveAndFlush(job);
                if (key != null) {
                    idempotencyService.claimInTransaction(key, requestPath, saved.getId());
                }
                return new CreatedJob(saved.getId(), DocumentJobView.from(saved));
            });
        } catch (DataIntegrityViolationException ex) {
            // Concurrent replay won the unique constraint; resolve to the existing job.
            log.info("Duplicate trigger for sourceDocumentId={} (key={}); returning existing job",
                    sourceDocumentId, key);
            if (key != null) {
                Optional<Long> mappedJobId = idempotencyService.findResourceId(key);
                if (mappedJobId.isPresent()) {
                    return get(mappedJobId.get());
                }
            }
            return jobRepository.findBySourceDocumentId(sourceDocumentId)
                    .map(DocumentJobView::from)
                    .orElseThrow(() -> ex);
        }
        if (created == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Job creation returned no result");
        }
        pipelineService.processAsync(created.jobId());
        return created.view();
    }

    /**
     * Retries a FAILED job. The FAILED -> PENDING transition is a conditional UPDATE, so a
     * replayed or concurrent retry cannot start the pipeline twice. A retry that is already
     * queued (PENDING) simply returns the job; all other states return 409.
     */
    public DocumentJobView retry(Long jobId) {
        DocumentJobEntity job = jobRepository.findById(jobId)
                .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));
        if (job.getStatus() == JobStatus.PENDING) {
            return DocumentJobView.from(job);
        }
        if (job.getStatus() != JobStatus.FAILED) {
            throw notRetryable(jobId, job.getStatus());
        }

        DocumentJobView accepted = transactionTemplate.execute(status -> {
            int updated = jobRepository.resetFailedToPending(
                    jobId, JobStatus.FAILED, JobStatus.PENDING, Instant.now());
            if (updated == 0) {
                return null;
            }
            return jobRepository.findById(jobId).map(DocumentJobView::from).orElse(null);
        });
        if (accepted == null) {
            DocumentJobEntity current = jobRepository.findById(jobId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));
            if (current.getStatus() == JobStatus.PENDING) {
                return DocumentJobView.from(current);
            }
            throw notRetryable(jobId, current.getStatus());
        }
        pipelineService.processAsync(jobId);
        return accepted;
    }

    @Transactional(readOnly = true)
    public DocumentJobView get(Long jobId) {
        return jobRepository.findById(jobId)
                .map(DocumentJobView::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));
    }

    private DocumentJobView claimedJob(String key) {
        Long jobId = idempotencyService.findResourceId(key)
                .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Idempotency-Key is already claimed by an unknown request"));
        return get(jobId);
    }

    private static BusinessException notRetryable(Long jobId, JobStatus status) {
        return new BusinessException(ErrorCode.JOB_NOT_RETRYABLE,
                "Job " + jobId + " is in status " + status + "; only FAILED jobs can be retried");
    }

    private record CreatedJob(Long jobId, DocumentJobView view) {
    }
}
