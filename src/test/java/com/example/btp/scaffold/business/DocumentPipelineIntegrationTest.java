package com.example.btp.scaffold.business;

import com.example.btp.scaffold.business.entity.DocumentJobEntity;
import com.example.btp.scaffold.business.entity.DocumentRecordEntity;
import com.example.btp.scaffold.business.entity.JobStatus;
import com.example.btp.scaffold.business.model.DocumentJobView;
import com.example.btp.scaffold.business.model.TriggerDocumentRequest;
import com.example.btp.scaffold.business.repository.DocumentJobRepository;
import com.example.btp.scaffold.business.repository.DocumentRecordRepository;
import com.example.btp.scaffold.business.service.DocumentJobService;
import com.example.btp.scaffold.integration.archive.ErpArchiveClient;
import com.example.btp.scaffold.integration.local.StubErpArchiveClient;
import com.example.btp.scaffold.integration.local.StubMailNotifier;
import com.example.btp.scaffold.integration.mail.MailNotifier;
import com.example.btp.scaffold.integration.storage.ObjectStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

@SpringBootTest
@ActiveProfiles("local")
class DocumentPipelineIntegrationTest {

    @Autowired
    private DocumentJobService jobService;

    @Autowired
    private DocumentJobRepository jobRepository;

    @Autowired
    private DocumentRecordRepository recordRepository;

    @Autowired
    private ObjectStore objectStore;

    @Autowired
    private MailNotifier mailNotifier;

    @Autowired
    private ErpArchiveClient erpArchiveClient;

    @Test
    void runsFullPipelineAndPersistsResults() throws Exception {
        DocumentJobView job = jobService.trigger(
                new TriggerDocumentRequest("INV-PIPE-1001", "pipeline-invoice.pdf", "ops@example.com"));
        assertThat(job.id()).isNotNull();
        assertThat(job.status()).isEqualTo(JobStatus.PENDING);

        DocumentJobEntity completed = awaitTerminal(job.id());

        assertThat(completed.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completed.getAttempts()).isEqualTo(1);
        assertThat(completed.getStoreKey()).isEqualTo("documents/INV-PIPE-1001/pipeline-invoice.pdf");
        assertThat(completed.getNotified()).isTrue();
        assertThat(completed.getArchiveUrl()).startsWith("https://erp.example.local/archive/INV-PIPE-1001/");
        assertThat(completed.getFinishedAt()).isNotNull();
        assertThat(objectStore.exists(completed.getStoreKey())).isTrue();
        assertThat(objectStore.get(completed.getStoreKey())).isPresent();

        DocumentRecordEntity record = recordRepository.findBySourceDocumentId("INV-PIPE-1001").orElseThrow();
        assertThat(record.getId()).isEqualTo(completed.getRecordId());
        assertThat(record.getDocumentNumber()).isEqualTo("DOC-PIPELINE-INVOICE");
        assertThat(record.getDocumentType()).isEqualTo("INVOICE");
        assertThat(record.getSupplierName()).isEqualTo("Demo Supplier");
        assertThat(record.getFileName()).isEqualTo("pipeline-invoice.pdf");
        assertThat(record.getStoreKey()).isEqualTo(completed.getStoreKey());
        assertThat(record.getArchiveUrl()).isEqualTo(completed.getArchiveUrl());
        assertThat(record.getParserProvider()).isEqualTo("local-stub");
        assertThat(record.getRawJson()).contains("documentNumber");
        assertThat(record.getSizeBytes()).isPositive();

        StubMailNotifier notifier = (StubMailNotifier) mailNotifier;
        assertThat(notifier.sentMails()).anySatisfy(mail -> {
            assertThat(mail.recipient()).isEqualTo("ops@example.com");
            assertThat(mail.subject()).contains("INV-PIPE-1001");
            assertThat(mail.body()).contains("DOC-PIPELINE-INVOICE");
        });
    }

    @Test
    void triggerIsIdempotentForExistingNonFailedJob() throws Exception {
        DocumentJobView first = jobService.trigger(
                new TriggerDocumentRequest("INV-IDEMPOTENT-1", "idem.pdf", null));
        DocumentJobView second = jobService.trigger(
                new TriggerDocumentRequest("INV-IDEMPOTENT-1", "idem.pdf", null));

        assertThat(second.id()).isEqualTo(first.id());
        DocumentJobEntity completed = awaitTerminal(first.id());
        assertThat(completed.getStatus()).isEqualTo(JobStatus.COMPLETED);

        DocumentJobView third = jobService.trigger(
                new TriggerDocumentRequest("INV-IDEMPOTENT-1", "idem.pdf", null));
        assertThat(third.id()).isEqualTo(first.id());
    }

    @Test
    void failedJobCanBeFixedAndRetried() throws Exception {
        DocumentJobView job = jobService.trigger(
                new TriggerDocumentRequest("INV-MALWARE-1", "eicar-sample.pdf", null));
        DocumentJobEntity failed = awaitTerminal(job.id());

        assertThat(failed.getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(failed.getErrorMessage()).contains("Malware detected");
        assertThat(failed.getAttempts()).isEqualTo(1);
        assertThat(recordRepository.findBySourceDocumentId("INV-MALWARE-1")).isEmpty();
        assertThat(failed.getNotified()).isFalse();

        // A replayed trigger for the same source returns the FAILED job instead of processing twice.
        DocumentJobView replayed = jobService.trigger(
                new TriggerDocumentRequest("INV-MALWARE-1", "eicar-sample.pdf", null));
        assertThat(replayed.id()).isEqualTo(job.id());
        assertThat(replayed.status()).isEqualTo(JobStatus.FAILED);
        assertThat(jobRepository.findAll().stream()
                .filter(j -> "INV-MALWARE-1".equals(j.getSourceDocumentId())))
                .hasSize(1);

        failed.setFileName("clean-after-retry.pdf");
        jobRepository.save(failed);
        DocumentJobView retried = jobService.retry(job.id());
        assertThat(retried.id()).isEqualTo(job.id());
        assertThat(retried.status()).isEqualTo(JobStatus.PENDING);

        DocumentJobEntity completed = awaitTerminal(job.id());
        assertThat(completed.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completed.getAttempts()).isEqualTo(2);
        assertThat(completed.getErrorMessage()).isNull();
        assertThat(recordRepository.findBySourceDocumentId("INV-MALWARE-1")).isPresent();
    }

    @Test
    void retryResumesAfterArchiveAndNotificationWithoutDuplicatingSideEffects() throws Exception {
        DocumentJobView job = jobService.trigger(
                new TriggerDocumentRequest("INV-RESUME-1", "resume.pdf", "ops@example.com"));
        DocumentJobEntity completed = awaitTerminal(job.id());

        assertThat(completed.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completed.getArchiveUrl()).isNotBlank();
        assertThat(completed.getNotified()).isTrue();

        StubErpArchiveClient erp = (StubErpArchiveClient) erpArchiveClient;
        StubMailNotifier notifier = (StubMailNotifier) mailNotifier;
        int archiveCalls = erp.archiveCalls();
        int mailCount = notifier.sentMails().size();

        // Simulate a failure after archiving and notification; the retry must resume, not repeat them.
        completed.setStatus(JobStatus.FAILED);
        completed.setErrorMessage("simulated failure after archiving");
        jobRepository.save(completed);

        DocumentJobView retried = jobService.retry(job.id());
        assertThat(retried.status()).isEqualTo(JobStatus.PENDING);

        DocumentJobEntity resumed = awaitTerminal(job.id());
        assertThat(resumed.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(resumed.getAttempts()).isEqualTo(2);
        assertThat(erp.archiveCalls()).isEqualTo(archiveCalls);
        assertThat(notifier.sentMails()).hasSize(mailCount);
    }

    @Test
    void concurrentTriggersForSameDocumentCreateSingleJob() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<DocumentJobView> trigger = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return jobService.trigger(
                        new TriggerDocumentRequest("INV-RACE-1", "race.pdf", null));
            };
            Future<DocumentJobView> first = pool.submit(trigger);
            Future<DocumentJobView> second = pool.submit(trigger);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            assertThat(first.get(10, TimeUnit.SECONDS).id())
                    .isEqualTo(second.get(10, TimeUnit.SECONDS).id());
            DocumentJobEntity completed = awaitTerminal(first.get().id());
            assertThat(completed.getStatus()).isEqualTo(JobStatus.COMPLETED);
            assertThat(completed.getAttempts()).isEqualTo(1);
            assertThat(jobRepository.findAll().stream()
                    .filter(j -> "INV-RACE-1".equals(j.getSourceDocumentId())))
                    .hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    private DocumentJobEntity awaitTerminal(Long jobId) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            DocumentJobEntity job = jobRepository.findById(jobId).orElseThrow();
            if (job.getStatus() == JobStatus.COMPLETED || job.getStatus() == JobStatus.FAILED) {
                return job;
            }
            Thread.sleep(50);
        }
        fail("Job " + jobId + " did not reach a terminal status within 10 seconds");
        return null;
    }
}
