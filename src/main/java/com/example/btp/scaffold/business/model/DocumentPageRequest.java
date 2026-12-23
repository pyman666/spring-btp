package com.example.btp.scaffold.business.model;

import com.example.btp.scaffold.common.jpa.PageRequestDTO;
import com.example.btp.scaffold.common.jpa.QueryField;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/**
 * Query parameters for the document list endpoint. Annotated fields become JPA predicates
 * automatically via {@link com.example.btp.scaffold.common.jpa.JpaQuery#page(PageRequestDTO)}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DocumentPageRequest extends PageRequestDTO {

    @QueryField(op = QueryField.Op.LIKE)
    private String documentNumber;

    @QueryField
    private String documentType;

    @QueryField(op = QueryField.Op.LIKE)
    private String supplierName;

    @QueryField
    private String currency;

    @QueryField(name = "documentDate", op = QueryField.Op.GE)
    private LocalDate documentDateFrom;

    @QueryField(name = "documentDate", op = QueryField.Op.LE)
    private LocalDate documentDateTo;
}
