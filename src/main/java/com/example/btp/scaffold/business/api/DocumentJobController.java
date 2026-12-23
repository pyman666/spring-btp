package com.example.btp.scaffold.business.api;

import com.example.btp.scaffold.business.model.DocumentJobView;
import com.example.btp.scaffold.business.model.TriggerDocumentRequest;
import com.example.btp.scaffold.business.service.DocumentJobService;
import com.example.btp.scaffold.common.idempotency.IdempotencyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
@Tag(name = "Document jobs", description = "Asynchronous PDF processing jobs")
public class DocumentJobController {

    private final DocumentJobService jobService;

    @PostMapping
    @PreAuthorize("hasAuthority('DocumentWrite')")
    @Operation(summary = "Start processing a source document",
            description = "Idempotent per sourceDocumentId (unique) and per optional Idempotency-Key header. "
                    + "A replayed request returns the existing job without processing it again.")
    public ResponseEntity<DocumentJobView> trigger(
            @Valid @RequestBody TriggerDocumentRequest request,
            @RequestHeader(value = IdempotencyService.HEADER, required = false) String idempotencyKey) {
        DocumentJobView job = jobService.trigger(request, idempotencyKey);
        return ResponseEntity.accepted()
                .location(URI.create("/api/jobs/" + job.id()))
                .body(job);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('DocumentRead')")
    @Operation(summary = "Get job status")
    public DocumentJobView get(@PathVariable Long id) {
        return jobService.get(id);
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAuthority('DocumentWrite')")
    @Operation(summary = "Retry a FAILED job")
    public ResponseEntity<DocumentJobView> retry(@PathVariable Long id) {
        DocumentJobView job = jobService.retry(id);
        return ResponseEntity.accepted()
                .location(URI.create("/api/jobs/" + job.id()))
                .body(job);
    }
}
