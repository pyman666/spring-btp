package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.jobscheduler.JobSchedulerClient;
import com.example.btp.scaffold.integration.jobscheduler.ScheduledJobDefinition;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class StubJobSchedulerClient implements JobSchedulerClient {

    @Override
    public void register(ScheduledJobDefinition definition) {
        log.info("[local job scheduler] registered job {} ({}) cron={} timezone={} callback={}",
                definition.jobId(), definition.name(), definition.cron(), definition.timezone(), definition.callbackUrl());
    }
}
