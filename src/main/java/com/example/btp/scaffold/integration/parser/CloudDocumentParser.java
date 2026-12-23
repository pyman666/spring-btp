package com.example.btp.scaffold.integration.parser;

import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.business.model.ExtractionResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Primary Document AI parser with AI Core LLM fallback. Keeping both behind the same
 * {@link DocumentParser} contract lets the pipeline stay unaware of provider differences.
 */
@Slf4j
@Component
@Profile("!local")
public class CloudDocumentParser implements DocumentParser {

    private final DocumentAiClient documentAiClient;
    private final AiCoreClient aiCoreClient;
    private final BtpProperties properties;

    public CloudDocumentParser(DocumentAiClient documentAiClient,
                               AiCoreClient aiCoreClient,
                               BtpProperties properties) {
        this.documentAiClient = documentAiClient;
        this.aiCoreClient = aiCoreClient;
        this.properties = properties;
    }

    @Override
    public ExtractionResult parse(byte[] content, String fileName) {
        try {
            return documentAiClient.parse(content, fileName);
        } catch (RuntimeException primaryFailure) {
            if (properties.getAiCore().getDeploymentId() == null
                    || properties.getAiCore().getDeploymentId().isBlank()) {
                throw primaryFailure;
            }
            log.warn("Document AI failed for {} ({}), falling back to AI Core",
                    fileName, primaryFailure.getMessage());
            try {
                return aiCoreClient.parse(content, fileName);
            } catch (RuntimeException fallbackFailure) {
                primaryFailure.addSuppressed(fallbackFailure);
                log.error("AI Core fallback also failed for {}", fileName, fallbackFailure);
                throw primaryFailure;
            }
        }
    }
}
