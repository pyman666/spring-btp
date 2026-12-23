package com.example.btp.scaffold.integration.customer;

public interface CustomerApiClient {

    DownloadedDocument download(String documentId);

    record DownloadedDocument(String fileName, String contentType, byte[] content) {
    }
}
