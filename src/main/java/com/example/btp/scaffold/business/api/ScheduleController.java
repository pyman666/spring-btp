package com.example.btp.scaffold.business.api;

import com.example.btp.scaffold.business.model.ScheduleRegistrationRequest;
import com.example.btp.scaffold.business.service.JobScheduleService;
import com.example.btp.scaffold.integration.jobscheduler.ScheduledJobDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/schedules")
@RequiredArgsConstructor
@Tag(name = "Schedules", description = "Register recurring triggers in Job Scheduling Service")
public class ScheduleController {

    private final JobScheduleService scheduleService;

    @PostMapping
    @PreAuthorize("hasAuthority('DocumentAdmin')")
    @Operation(summary = "Register or update a scheduled job")
    public ResponseEntity<ScheduledJobDefinition> register(@Valid @RequestBody ScheduleRegistrationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(scheduleService.register(request));
    }
}
