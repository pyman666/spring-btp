package com.example.btp.scaffold.integration.jobscheduler;

public interface JobSchedulerClient {

    void register(ScheduledJobDefinition definition);
}
