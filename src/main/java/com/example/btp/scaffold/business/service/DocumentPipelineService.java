package com.example.btp.scaffold.business.service;

import com.example.btp.scaffold.business.entity.DocumentJobEntity;
import com.example.btp.scaffold.business.entity.DocumentRecordEntity;
import com.example.btp.scaffold.business.entity.JobStatus;
import com.example.btp.scaffold.business.model.ExtractionResult;
import com.example.btp.scaffold.business.repository.DocumentJobRepository;
import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.archive.ErpArchiveClient;
import com.example.btp.scaffold.integration.customer.CustomerApiClient;
import com.example.btp.scaffold.integration.customer.CustomerApiClient.DownloadedDocument;
import com.example.btp.scaffold.integration.mail.MailNotifier;
import com.example.btp.scaffold.integration.parser.DocumentParser;
import com.example.btp.scaffold.integration.scan.MalwareScanner;
import com.example.btp.scaffold.integration.storage.ObjectStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Optional;

/**
 * Orchestrates the document pipeline:
 * fetch through Destination -> malware scan -> store in Object Store -> parse (Document AI /
 * AI Core fallback) -> persist to HANA -> archive to ERP through Connectivity -> notify by Graph.
 * <p>
 * Each stage persists the job status before calling the next remote system, so no database
 * transaction is held across an HTTP call. A retry resumes from the last persisted stage:
 * stored content is read back from Object Store, an existing record skips parsing, a recorded
 * archive URL skips ERP archiving and a notified job skips the mail, so network-level replays
 * and retries do not duplicate non-idempotent side effects.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentPipelineService {

    private static final String DEFAULT_CONTENT_TYPE = "application/pdf";

    private final DocumentJobRepository jobRepository;
    private final DocumentRecordService recordService;
    private final CustomerApiClient customerApiClient;
    private final MalwareScanner malwareScanner;
    private final ObjectStore objectStore;
    private final DocumentParser documentParser;
    private final ErpArchiveClient erpArchiveClient;
    private final MailNotifier mailNotifier;
    private final BtpProperties properties;

    @Async("documentTaskExecutor")
    public void processAsync(Long jobId) {
        process(jobId);
    }

    public void process(Long jobId) {
        DocumentJobEntity job = jobRepository.findById(jobId)
                .orElseThrow(() -> new BusinessException(ErrorCode.JOB_NOT_FOUND));
        if (job.getStatus() == JobStatus.COMPLETED) {
            log.info("Job {} is already completed; skipping duplicate execution", jobId);
            return;
        }
        job.setAttempts((job.getAttempts() == null ? 0 : job.getAttempts()) + 1);
        job.setStartedAt(Instant.now());
        job.setFinishedAt(null);
        job.setErrorMessage(null);
        try {
            DownloadedDocument document = loadDocument(job);

            DocumentRecordEntity record = recordService.find(job.getRecordId()).orElse(null);
            ExtractionResult extraction;
            if (record != null) {
                log.info("Job {} resuming after parsing; reusing record {}", jobId, record.getId());
                extraction = ExtractionResult.from(record);
            } else {
                transition(job, JobStatus.PARSING);
                extraction = documentParser.parse(document.content(), document.fileName());
                record = recordService.upsert(extraction, job.getSourceDocumentId(), document.fileName(),
                        document.contentType(), document.content().length, job.getStoreKey());
                job.setRecordId(record.getId());
            }

            String archiveUrl = job.getArchiveUrl();
            if (!StringUtils.hasText(archiveUrl)) {
                transition(job, JobStatus.ARCHIVING);
                archiveUrl = erpArchiveClient.archive(document.content(), job.getSourceDocumentId(),
                        document.fileName());
                job.setArchiveUrl(archiveUrl);
                if (StringUtils.hasText(archiveUrl)) {
                    recordService.updateArchiveUrl(record.getId(), archiveUrl);
                }
            } else {
                log.info("Job {} resuming after archiving; reusing archive URL", jobId);
            }

            if (!Boolean.TRUE.equals(job.getNotified())) {
                transition(job, JobStatus.NOTIFYING);
                String recipient = StringUtils.hasText(job.getNotifyEmail())
                        ? job.getNotifyEmail() : properties.getNotification().getDefaultRecipient();
                if (StringUtils.hasText(recipient)) {
                    mailNotifier.send(recipient,
                            "Document " + job.getSourceDocumentId() + " processed",
                            buildNotificationBody(job, extraction, archiveUrl));
                    job.setNotified(true);
                    jobRepository.save(job);
                }
            }

            job.setStatus(JobStatus.COMPLETED);
            job.setFinishedAt(Instant.now());
            jobRepository.save(job);
            log.info("Document job {} completed (document={}, notification={})",
                    job.getId(), job.getSourceDocumentId(), Boolean.TRUE.equals(job.getNotified()) ? "sent" : "skipped");
        } catch (Exception e) {
            log.error("Document job {} failed while {} (document={})",
                    job.getId(), job.getStatus(), job.getSourceDocumentId(), e);
            job.setStatus(JobStatus.FAILED);
            job.setErrorMessage(truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 2000));
            job.setFinishedAt(Instant.now());
            jobRepository.save(job);
        }
    }

    private DownloadedDocument loadDocument(DocumentJobEntity job) {
        if (StringUtils.hasText(job.getStoreKey())) {
            Optional<byte[]> stored = objectStore.get(job.getStoreKey());
            if (stored.isPresent()) {
                String contentType = StringUtils.hasText(job.getContentType())
                        ? job.getContentType() : DEFAULT_CONTENT_TYPE;
                String fileName = StringUtils.hasText(job.getFileName())
                        ? job.getFileName() : job.getSourceDocumentId() + ".pdf";
                log.info("Job {} resuming from Object Store key {}", job.getId(), job.getStoreKey());
                return new DownloadedDocument(fileName, contentType, stored.get());
            }
        }

        transition(job, JobStatus.FETCHING);
        DownloadedDocument document = customerApiClient.download(job.getSourceDocumentId());
        if (document.content() == null || document.content().length == 0) {
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Customer API returned an empty document for " + job.getSourceDocumentId());
        }
        String fileName = StringUtils.hasText(job.getFileName()) ? job.getFileName() : document.fileName();
        if (!StringUtils.hasText(fileName)) {
            fileName = job.getSourceDocumentId() + ".pdf";
        }
        job.setFileName(fileName);
        String contentType = StringUtils.hasText(document.contentType())
                ? document.contentType() : DEFAULT_CONTENT_TYPE;
        job.setContentType(contentType);

        transition(job, JobStatus.SCANNING);
        malwareScanner.scan(document.content(), fileName);

        transition(job, JobStatus.STORING);
        String storeKey = buildStoreKey(job.getSourceDocumentId(), fileName);
        objectStore.put(storeKey, document.content(), contentType);
        job.setStoreKey(storeKey);
        return new DownloadedDocument(fileName, contentType, document.content());
    }

    private void transition(DocumentJobEntity job, JobStatus status) {
        job.setStatus(status);
        jobRepository.save(job);
    }

    private String buildStoreKey(String sourceDocumentId, String fileName) {
        return "documents/" + sanitizeKeyPart(sourceDocumentId) + "/" + sanitizeKeyPart(fileName);
    }

    private static String sanitizeKeyPart(String value) {
        String safe = value.replaceAll("[^A-Za-z0-9._-]", "_");
        while (safe.contains("..")) {
            safe = safe.replace("..", "_");
        }
        return safe.isEmpty() ? "document" : safe;
    }

    private String buildNotificationBody(DocumentJobEntity job, ExtractionResult extraction, String archiveUrl) {
        StringBuilder body = new StringBuilder();
        body.append("Document ").append(job.getSourceDocumentId()).append(" has been processed.\n\n");
        body.append("Document number: ").append(extraction.documentNumber()).append('\n');
        body.append("Document type: ").append(extraction.documentType()).append('\n');
        body.append("Supplier: ").append(extraction.supplierName()).append('\n');
        if (extraction.totalAmount() != null) {
            body.append("Amount: ").append(extraction.totalAmount()).append(' ')
                    .append(extraction.currency()).append('\n');
        }
        if (StringUtils.hasText(archiveUrl)) {
            body.append("Archive URL: ").append(archiveUrl).append('\n');
        }
        return body.toString();
    }

    private static String truncate(String value, int max) {
        String normalized = value == null ? "Unknown error" : value;
        return normalized.length() <= max ? normalized : normalized.substring(0, max);
    }
}
