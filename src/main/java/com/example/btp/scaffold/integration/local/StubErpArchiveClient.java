package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.archive.ErpArchiveClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

public class StubErpArchiveClient implements ErpArchiveClient {

    private final AtomicInteger archiveCalls = new AtomicInteger();

    @Override
    public String archive(byte[] content, String sourceDocumentId, String fileName) {
        archiveCalls.incrementAndGet();
        String safeName = URLEncoder.encode(fileName == null ? "document.pdf" : fileName, StandardCharsets.UTF_8);
        return "https://erp.example.local/archive/" + sourceDocumentId + "/" + safeName;
    }

    public int archiveCalls() {
        return archiveCalls.get();
    }
}
