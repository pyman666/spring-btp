package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.customer.CustomerApiClient;

import java.nio.charset.StandardCharsets;

public class StubCustomerApiClient implements CustomerApiClient {

    @Override
    public DownloadedDocument download(String documentId) {
        String fileName = documentId + ".pdf";
        byte[] pdf = ("%PDF-1.4\n% local stub document " + documentId + "\n%%EOF\n")
                .getBytes(StandardCharsets.UTF_8);
        return new DownloadedDocument(fileName, "application/pdf", pdf);
    }
}
