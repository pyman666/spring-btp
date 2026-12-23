package com.example.btp.scaffold.business;

import com.example.btp.scaffold.business.entity.DocumentJobEntity;
import com.example.btp.scaffold.business.entity.JobStatus;
import com.example.btp.scaffold.business.repository.DocumentJobRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class DocumentApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DocumentJobRepository jobRepository;

    @Test
    void triggerRejectsMissingSourceDocumentId() throws Exception {
        mockMvc.perform(post("/api/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileName\":\"invoice.pdf\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.sourceDocumentId").exists());
    }

    @Test
    void triggerProcessesDocumentAndExposesQueryableRecords() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sourceDocumentId":"INV-API-1","fileName":"api-invoice.pdf","notifyEmail":"api@example.com"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.sourceDocumentId").value("INV-API-1"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        JsonNode createdBody = objectMapper.readTree(created.getResponse().getContentAsString());
        long jobId = createdBody.path("id").asLong();
        assertThat(jobId).isPositive();
        assertThat(created.getResponse().getHeader("Location")).isEqualTo("/api/jobs/" + jobId);

        awaitCompleted(jobId);

        mockMvc.perform(get("/api/jobs/{id}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.notified").value(true))
                .andExpect(jsonPath("$.recordId").isNumber());

        mockMvc.perform(get("/api/documents")
                        .param("documentNumber", "API-INVOICE")
                        .param("supplierName", "demo")
                        .param("current", "1")
                        .param("size", "10")
                        .param("descs", "updatedAt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.current").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.records[0].sourceDocumentId").value("INV-API-1"))
                .andExpect(jsonPath("$.records[0].documentNumber").value("DOC-API-INVOICE"))
                .andExpect(jsonPath("$.records[0].documentType").value("INVOICE"));
    }

    @Test
    void invalidFiltersAndMissingResourcesReturnProblemDetails() throws Exception {
        mockMvc.perform(get("/api/documents")
                        .param("documentDateFrom", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/jobs/{id}", 987654))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        mockMvc.perform(post("/api/jobs/{id}/retry", 987654))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        mockMvc.perform(get("/api/documents/{id}", 987654))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DOCUMENT_NOT_FOUND"));
    }

    @Test
    void unknownEndpointWrongMethodAndMediaTypeReturnProperProblemStatus() throws Exception {
        mockMvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(put("/api/jobs"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));

        mockMvc.perform(post("/api/jobs")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void retryingCompletedJobIsRejectedAsConflict() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceDocumentId\":\"INV-API-RETRY\",\"fileName\":\"retry.pdf\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        long jobId = objectMapper.readTree(created.getResponse().getContentAsString()).path("id").asLong();
        awaitCompleted(jobId);

        mockMvc.perform(post("/api/jobs/{id}/retry", jobId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JOB_NOT_RETRYABLE"));
    }

    @Test
    void triggerReplaysWithSameIdempotencyKeyReturnSameJob() throws Exception {
        String body = """
                {"sourceDocumentId":"INV-API-KEY-1","fileName":"idem-key.pdf"}
                """;
        MvcResult first = mockMvc.perform(post("/api/jobs")
                        .header("Idempotency-Key", "client-request-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andReturn();
        JsonNode firstBody = objectMapper.readTree(first.getResponse().getContentAsString());
        long jobId = firstBody.path("id").asLong();
        String location = first.getResponse().getHeader("Location");
        awaitCompleted(jobId);

        // Network-level replay with the same key returns the same job and does not reprocess it.
        mockMvc.perform(post("/api/jobs")
                        .header("Idempotency-Key", "client-request-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", location))
                .andExpect(jsonPath("$.id").value(jobId))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(jobRepository.findAll().stream()
                .filter(j -> "INV-API-KEY-1".equals(j.getSourceDocumentId())))
                .hasSize(1);

        mockMvc.perform(post("/api/jobs")
                        .header("Idempotency-Key", "x".repeat(129))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceDocumentId\":\"INV-API-KEY-TOO-LONG\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void schedulerCallbackReplayReturnsSameJob() throws Exception {
        String body = "{\"sourceDocumentId\":\"INV-SCHED-REPLAY\"}";
        MvcResult first = mockMvc.perform(post("/api/job-scheduler/trigger")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        long jobId = objectMapper.readTree(first.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/job-scheduler/trigger")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(jobId));

        assertThat(jobRepository.findAll().stream()
                .filter(j -> "INV-SCHED-REPLAY".equals(j.getSourceDocumentId())))
                .hasSize(1);
    }

    @Test
    void schedulerCallbackAndScheduleRegistrationWork() throws Exception {
        mockMvc.perform(post("/api/job-scheduler/trigger")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceDocumentId\":\"INV-SCHED-1\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.sourceDocumentId").value("INV-SCHED-1"));

        mockMvc.perform(post("/api/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "jobId": "nightly-document-batch",
                                  "name": "Nightly document batch",
                                  "description": "Runs the document processing pipeline",
                                  "cron": "0 0 2 * * *",
                                  "callbackUrl": "https://app.example.com/api/job-scheduler/trigger"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.jobId").value("nightly-document-batch"))
                .andExpect(jsonPath("$.cron").value("0 0 2 * * *"))
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(post("/api/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobId\":\"missing-cron\",\"name\":\"Broken\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.cron").exists());
    }

    private void awaitCompleted(long jobId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            DocumentJobEntity job = jobRepository.findById(jobId).orElseThrow();
            if (job.getStatus() == JobStatus.COMPLETED) {
                return;
            }
            if (job.getStatus() == JobStatus.FAILED) {
                throw new AssertionError("Job failed: " + job.getErrorMessage());
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Job " + jobId + " did not complete within 10 seconds");
    }
}
