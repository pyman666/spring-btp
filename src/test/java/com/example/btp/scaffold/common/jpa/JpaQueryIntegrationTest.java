package com.example.btp.scaffold.common.jpa;

import com.example.btp.scaffold.business.entity.DocumentRecordEntity;
import com.example.btp.scaffold.business.model.DocumentPageRequest;
import com.example.btp.scaffold.business.repository.DocumentRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("local")
class JpaQueryIntegrationTest {

    @Autowired
    private DocumentRecordRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    @Test
    void annotatedFiltersCombineWithSortingAndPaging() {
        save("SRC-A", "DOC-100", "INVOICE", "Alpha GmbH", "EUR", "120.00",
                LocalDate.of(2026, 1, 10));
        save("SRC-B", "DOC-200", "INVOICE", "Beta AG", "EUR", "340.00",
                LocalDate.of(2026, 2, 15));
        save("SRC-C", "DOC-300", "CREDIT", "Alpha GmbH", "USD", "200.00",
                LocalDate.of(2026, 3, 20));

        DocumentPageRequest request = new DocumentPageRequest();
        request.setDocumentNumber("doc");
        request.setCurrency("EUR");
        request.setDocumentDateFrom(LocalDate.of(2026, 1, 1));
        request.setDocumentDateTo(LocalDate.of(2026, 2, 28));
        request.setCurrent(1);
        request.setSize(1);
        request.setDescs("totalAmount");

        PageResponseDTO<DocumentRecordEntity> firstPage = JpaQuery.of(repository)
                .page(request)
                .list();

        assertThat(firstPage.getTotal()).isEqualTo(2);
        assertThat(firstPage.getPages()).isEqualTo(2);
        assertThat(firstPage.getSize()).isEqualTo(1);
        assertThat(firstPage.getRecords())
                .extracting(DocumentRecordEntity::getSourceDocumentId)
                .containsExactly("SRC-B");

        request.setCurrent(2);
        PageResponseDTO<DocumentRecordEntity> secondPage = JpaQuery.of(repository)
                .page(request)
                .list();
        assertThat(secondPage.getRecords())
                .extracting(DocumentRecordEntity::getSourceDocumentId)
                .containsExactly("SRC-A");
    }

    @Test
    void fluentQuerySupportsOrGroupsAndLikeEscaping() {
        save("SRC-1", "INV_100%", "INVOICE", "Northwind", "EUR", "50.00", LocalDate.of(2026, 5, 1));
        save("SRC-2", "INV-200", "CREDIT", "Contoso", "EUR", "75.00", LocalDate.of(2026, 6, 1));
        save("SRC-3", "INV-300", "INVOICE", "Contoso", "USD", "90.00", LocalDate.of(2026, 7, 1));

        PageResponseDTO<DocumentRecordEntity> result = JpaQuery.of(repository)
                .eq(DocumentRecordEntity::getCurrency, "EUR")
                .or(q -> q.like(DocumentRecordEntity::getDocumentNumber, "INV_100%")
                        .like(DocumentRecordEntity::getSupplierName, "Contoso"))
                .orderByAsc(DocumentRecordEntity::getSourceDocumentId)
                .list();

        assertThat(result.getTotal()).isEqualTo(2);
        assertThat(result.getRecords())
                .extracting(DocumentRecordEntity::getSourceDocumentId)
                .containsExactly("SRC-1", "SRC-2");
    }

    @Test
    void sortsByRequestFieldsWhenNoExplicitOrderIsGiven() {
        save("SRC-Z", "DOC-1", "INVOICE", "Zeta", "EUR", "10.00", LocalDate.of(2026, 1, 1));
        save("SRC-A", "DOC-2", "INVOICE", "Alpha", "EUR", "20.00", LocalDate.of(2026, 1, 1));
        save("SRC-M", "DOC-3", "INVOICE", "Mid", "EUR", "30.00", LocalDate.of(2026, 1, 1));

        PageRequestDTO request = new PageRequestDTO();
        request.setAscs("supplierName,unknownField");

        PageResponseDTO<DocumentRecordEntity> result = JpaQuery.of(repository)
                .page(request)
                .list();

        assertThat(result.getRecords())
                .extracting(DocumentRecordEntity::getSupplierName)
                .containsExactly("Alpha", "Mid", "Zeta");
    }

    @Test
    void listAllReturnsUnpagedMatches() {
        save("SRC-1", "DOC-1", "INVOICE", "Same", "EUR", "10.00", LocalDate.of(2026, 1, 1));
        save("SRC-2", "DOC-2", "INVOICE", "Same", "EUR", "20.00", LocalDate.of(2026, 1, 1));

        assertThat(JpaQuery.of(repository).eq(DocumentRecordEntity::getSupplierName, "Same").listAll())
                .hasSize(2);
    }

    private void save(String sourceId,
                      String documentNumber,
                      String documentType,
                      String supplierName,
                      String currency,
                      String totalAmount,
                      LocalDate documentDate) {
        DocumentRecordEntity entity = new DocumentRecordEntity();
        entity.setSourceDocumentId(sourceId);
        entity.setFileName(sourceId + ".pdf");
        entity.setContentType("application/pdf");
        entity.setSizeBytes(1024L);
        entity.setStoreKey("documents/" + sourceId + "/" + sourceId + ".pdf");
        entity.setDocumentNumber(documentNumber);
        entity.setDocumentType(documentType);
        entity.setSupplierName(supplierName);
        entity.setDocumentDate(documentDate);
        entity.setTotalAmount(new BigDecimal(totalAmount));
        entity.setCurrency(currency);
        entity.setSummary("Test record " + sourceId);
        entity.setRawJson("{}");
        entity.setParserProvider("test");
        repository.save(entity);
    }
}
