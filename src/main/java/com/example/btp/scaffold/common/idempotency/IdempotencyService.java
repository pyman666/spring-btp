package com.example.btp.scaffold.common.idempotency;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Database-backed idempotency for POST endpoints.
 * <p>
 * Network jitter (gateway resend, HTTP client retry) can deliver the same POST twice. A plain
 * "select then insert" check is not enough: two concurrent deliveries both see no row. The
 * primary key of {@code IDEMPOTENCY_RECORD} makes claiming the key atomic, so only one request
 * creates or processes data.
 * <p>
 * Clients send {@code Idempotency-Key: <unique value>} and reuse that value when retrying.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    /** Standard request header; send the same value when retrying a request. */
    public static final String HEADER = "Idempotency-Key";

    public static final int MAX_KEY_LENGTH = 128;

    private final IdempotencyRecordRepository repository;
    private final PlatformTransactionManager transactionManager;
    private final BtpProperties properties;

    /**
     * @return trimmed key, or {@code null} when the header is absent or blank
     * @throws BusinessException when the key is longer than {@value #MAX_KEY_LENGTH} characters
     */
    public String normalizeKey(String headerValue) {
        if (!StringUtils.hasText(headerValue)) {
            return null;
        }
        String key = headerValue.trim();
        if (key.length() > MAX_KEY_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    HEADER + " must not exceed " + MAX_KEY_LENGTH + " characters");
        }
        return key;
    }

    /** Resource id previously mapped to {@code key}, if any. */
    public Optional<Long> findResourceId(String key) {
        if (key == null) {
            return Optional.empty();
        }
        return repository.findById(key).map(IdempotencyRecordEntity::getResourceId);
    }

    /**
     * Claims {@code key} in its own transaction, for endpoints that attach the key to an
     * already existing resource.
     *
     * @return {@code true} when this call won the key; {@code false} when it was already claimed
     */
    public boolean claim(String key, String requestPath, Long resourceId) {
        if (key == null) {
            return true;
        }
        try {
            requiresNew().executeWithoutResult(status ->
                    repository.saveAndFlush(new IdempotencyRecordEntity(key, requestPath, resourceId)));
            return true;
        } catch (DataIntegrityViolationException ex) {
            log.info("Idempotency key already claimed; treating request as replay");
            return false;
        }
    }

    /**
     * Inserts the claim as part of the caller's transaction so resource creation and key claim
     * commit (or roll back) atomically. A concurrent insert of the same key propagates
     * {@link DataIntegrityViolationException} to the caller.
     */
    public void claimInTransaction(String key, String requestPath, Long resourceId) {
        repository.saveAndFlush(new IdempotencyRecordEntity(key, requestPath, resourceId));
    }

    /** Removes expired keys so the ledger does not grow without bound. */
    @Scheduled(cron = "${btp.idempotency.cleanup-cron:0 17 3 * * *}")
    @Transactional
    public void purgeExpired() {
        int retentionDays = properties.getIdempotency().getRetentionDays();
        if (retentionDays <= 0) {
            return;
        }
        Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
        long deleted = repository.deleteByCreatedAtBefore(cutoff);
        if (deleted > 0) {
            log.info("Purged {} idempotency records older than {}", deleted, cutoff);
        }
    }

    private TransactionTemplate requiresNew() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }
}
