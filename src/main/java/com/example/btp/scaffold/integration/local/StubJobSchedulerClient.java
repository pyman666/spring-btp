package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.jobscheduler.JobSchedulerClient;
import com.example.btp.scaffold.integration.jobscheduler.ScheduledJobDefinition;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
public class StubJobSchedulerClient implements JobSchedulerClient {

    private final List<ScheduledJobDefinition> registered = new CopyOnWriteArrayList<>();

    @Override
    public void register(ScheduledJobDefinition definition) {
        registered.add(definition);
        log.info("[local job scheduler] registered job {} ({}) cron={} timezone={} callback={}",
                definition.jobId(), definition.name(), definition.cron(), definition.timezone(), definition.callbackUrl());
    }

    public List<ScheduledJobDefinition> registered() {
        return List.copyOf(registered);
    }
}
