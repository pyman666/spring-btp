package com.example.btp.scaffold.integration.local;

import com.example.btp.scaffold.integration.archive.ErpArchiveClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class StubErpArchiveClient implements ErpArchiveClient {

    @Override
    public String archive(byte[] content, String sourceDocumentId, String fileName) {
        String safeName = URLEncoder.encode(fileName == null ? "document.pdf" : fileName, StandardCharsets.UTF_8);
        return "https://erp.example.local/archive/" + sourceDocumentId + "/" + safeName;
    }
}
