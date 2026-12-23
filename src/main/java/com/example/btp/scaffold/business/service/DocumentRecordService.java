package com.example.btp.scaffold.business.service;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.common.jpa.JpaQuery;
import com.example.btp.scaffold.common.jpa.PageResponseDTO;
import com.example.btp.scaffold.business.entity.DocumentRecordEntity;
import com.example.btp.scaffold.business.model.DocumentPageRequest;
import com.example.btp.scaffold.business.model.DocumentRecordView;
import com.example.btp.scaffold.business.model.ExtractionResult;
import com.example.btp.scaffold.business.repository.DocumentRecordRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentRecordService {

    private final DocumentRecordRepository repository;
    private final ObjectMapper objectMapper;

    /**
     * Inserts or updates the parsed record for a source document, making retries idempotent.
     * Short transaction: no remote calls happen while the database transaction is open.
     */
    @Transactional
    public DocumentRecordEntity upsert(ExtractionResult result,
                                       String sourceDocumentId,
                                       String fileName,
                                       String contentType,
                                       long sizeBytes,
                                       String storeKey) {
        DocumentRecordEntity entity = repository.findBySourceDocumentId(sourceDocumentId)
                .orElseGet(DocumentRecordEntity::new);
        entity.setSourceDocumentId(sourceDocumentId);
        entity.setFileName(fileName);
        entity.setContentType(contentType);
        entity.setSizeBytes(sizeBytes);
        entity.setStoreKey(storeKey);
        entity.setDocumentNumber(result.documentNumber());
        entity.setDocumentType(result.documentType());
        entity.setSupplierName(result.supplierName());
        entity.setDocumentDate(result.documentDate());
        entity.setTotalAmount(result.totalAmount());
        entity.setCurrency(result.currency());
        entity.setSummary(result.summary());
        entity.setParserProvider(result.parserProvider());
        entity.setRawJson(writeRawJson(result));
        return repository.save(entity);
    }

    @Transactional(readOnly = true)
    public Optional<DocumentRecordEntity> find(Long id) {
        return id == null ? Optional.empty() : repository.findById(id);
    }

    @Transactional
    public void updateArchiveUrl(Long recordId, String archiveUrl) {
        repository.findById(recordId).ifPresent(entity -> {
            entity.setArchiveUrl(archiveUrl);
            repository.save(entity);
        });
    }

    @Transactional(readOnly = true)
    public PageResponseDTO<DocumentRecordView> page(DocumentPageRequest request) {
        if (!StringUtils.hasText(request.getAscs()) && !StringUtils.hasText(request.getDescs())) {
            request.setDescs("updatedAt");
        }
        PageResponseDTO<DocumentRecordEntity> page = JpaQuery.of(repository)
                .page(request)
                .list();
        PageResponseDTO<DocumentRecordView> response = new PageResponseDTO<>();
        response.setRecords(page.getRecords().stream().map(DocumentRecordView::from).toList());
        response.setTotal(page.getTotal());
        response.setPages(page.getPages());
        response.setCurrent(page.getCurrent());
        response.setSize(page.getSize());
        return response;
    }

    @Transactional(readOnly = true)
    public DocumentRecordView get(Long id) {
        return repository.findById(id)
                .map(DocumentRecordView::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND));
    }

    private String writeRawJson(ExtractionResult result) {
        try {
            return objectMapper.writeValueAsString(result.raw());
        } catch (Exception e) {
            log.warn("Unable to serialize raw extraction payload: {}", e.getMessage());
            return "{}";
        }
    }
}
