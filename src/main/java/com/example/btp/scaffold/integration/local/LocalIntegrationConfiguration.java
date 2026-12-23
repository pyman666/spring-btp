package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.archive.ErpArchiveClient;
import com.example.btp.scaffold.integration.customer.CustomerApiClient;
import com.example.btp.scaffold.integration.credential.CredentialProvider;
import com.example.btp.scaffold.integration.jobscheduler.JobSchedulerClient;
import com.example.btp.scaffold.integration.mail.MailNotifier;
import com.example.btp.scaffold.integration.parser.DocumentParser;
import com.example.btp.scaffold.integration.scan.MalwareScanner;
import com.example.btp.scaffold.integration.storage.ObjectStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * In-memory adapters for the {@code local} profile. Every external BTP dependency is replaced
 * by a deterministic stub so the application and its tests run without a subaccount.
 */
@Configuration
@Profile("local")
public class LocalIntegrationConfiguration {

    @Bean
    public CustomerApiClient customerApiClient() {
        return new StubCustomerApiClient();
    }

    @Bean
    public MalwareScanner malwareScanner() {
        return new StubMalwareScanner();
    }

    @Bean
    public ObjectStore objectStore() {
        return new InMemoryObjectStore();
    }

    @Bean
    public DocumentParser documentParser() {
        return new StubDocumentParser();
    }

    @Bean
    public CredentialProvider credentialProvider() {
        return new StubCredentialProvider();
    }

    @Bean
    public MailNotifier mailNotifier() {
        return new StubMailNotifier();
    }

    @Bean
    public ErpArchiveClient erpArchiveClient() {
        return new StubErpArchiveClient();
    }

    @Bean
    public JobSchedulerClient jobSchedulerClient() {
        return new StubJobSchedulerClient();
    }
}
