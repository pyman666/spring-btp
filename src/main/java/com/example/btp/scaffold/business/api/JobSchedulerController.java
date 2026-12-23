package com.example.btp.scaffold.business.api;

import com.example.btp.scaffold.business.model.DocumentJobView;
import com.example.btp.scaffold.business.model.ScheduledTriggerRequest;
import com.example.btp.scaffold.business.service.DocumentJobService;
import com.example.btp.scaffold.common.idempotency.IdempotencyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Action endpoint invoked by SAP Job Scheduling Service. The scheduler authenticates with an
 * OAuth token carrying the {@code JobScheduler} scope, which is mapped from the XSUAA scope
 * {@code $XSAPPNAME.JobScheduler}.
 */
@RestController
@RequestMapping("/api/job-scheduler")
@RequiredArgsConstructor
@Tag(name = "Job Scheduler", description = "Callback endpoint for scheduled triggers")
public class JobSchedulerController {

    private final DocumentJobService jobService;

    @PostMapping("/trigger")
    @PreAuthorize("hasAnyAuthority('JobScheduler', 'DocumentWrite', 'DocumentAdmin')")
    @Operation(summary = "Scheduled trigger callback",
            description = "Starts a job for the document id in the body, or a daily scheduled marker id. "
                    + "Replays with the same id or Idempotency-Key return the existing job.")
    public ResponseEntity<DocumentJobView> trigger(
            @RequestBody(required = false) ScheduledTriggerRequest request,
            @RequestHeader(value = IdempotencyService.HEADER, required = false) String idempotencyKey) {
        return ResponseEntity.accepted().body(jobService.triggerScheduled(request, idempotencyKey));
    }
}
