package com.example.btp.scaffold.business.repository;

import com.example.btp.scaffold.business.entity.DocumentRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface DocumentRecordRepository
        extends JpaRepository<DocumentRecordEntity, Long>, JpaSpecificationExecutor<DocumentRecordEntity> {

    Optional<DocumentRecordEntity> findBySourceDocumentId(String sourceDocumentId);
}
