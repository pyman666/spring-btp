package com.example.btp.scaffold.business.api;

import com.example.btp.scaffold.common.jpa.PageResponseDTO;
import com.example.btp.scaffold.business.model.DocumentPageRequest;
import com.example.btp.scaffold.business.model.DocumentRecordView;
import com.example.btp.scaffold.business.service.DocumentRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
@Tag(name = "Documents", description = "Parsed business documents for frontend consumption")
public class DocumentRecordController {

    private final DocumentRecordService recordService;

    @GetMapping
    @PreAuthorize("hasAuthority('DocumentRead')")
    @Operation(summary = "Page parsed documents",
            description = "Filters: documentNumber, documentType, supplierName, currency, date range. "
                    + "Sorting: ascs / descs (comma-separated entity fields).")
    public PageResponseDTO<DocumentRecordView> page(@ModelAttribute DocumentPageRequest request) {
        return recordService.page(request);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('DocumentRead')")
    @Operation(summary = "Get one parsed document")
    public DocumentRecordView get(@PathVariable Long id) {
        return recordService.get(id);
    }
}
