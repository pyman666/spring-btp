package com.example.btp.scaffold.integration.archive;

public interface ErpArchiveClient {

    /**
     * Archives the PDF in the downstream ERP system.
     *
     * @return the archive URL reported by ERP, or {@code null} when ERP accepted the document
     *         without returning a link
     */
    String archive(byte[] content, String sourceDocumentId, String fileName);
}
