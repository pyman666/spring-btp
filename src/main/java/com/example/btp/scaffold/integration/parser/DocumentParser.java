package com.example.btp.scaffold.integration.parser;

import com.example.btp.scaffold.business.model.ExtractionResult;

public interface DocumentParser {

    ExtractionResult parse(byte[] content, String fileName);
}
