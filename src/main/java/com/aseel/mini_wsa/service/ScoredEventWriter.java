package com.aseel.mini_wsa.service;

import java.time.Duration;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aseel.mini_wsa.entity.SecurityEventEntity;
import com.aseel.mini_wsa.model.SecurityEvent;
import com.aseel.mini_wsa.repository.EventInsertRepository;
import com.aseel.mini_wsa.repository.SecurityEventRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Scores and inserts an event while holding a per-IP advisory lock, so concurrent
 * events from the same IP are counted one after another. The lock is released
 * when the transaction commits or rolls back.
 */
@Service
public class ScoredEventWriter {

    // First key of the two-key advisory lock, reserved for repeat-offender scoring.
    private static final int REPEAT_OFFENDER_LOCK_NAMESPACE = 1;
    private static final Duration REPEAT_OFFENDER_WINDOW = Duration.ofMinutes(10);

    @PersistenceContext
    private EntityManager entityManager;

    private final SecurityEventRepository securityEventRepository;
    private final EventEnrichmentService eventEnrichmentService;
    private final EventInsertRepository eventInsertRepository;

    public ScoredEventWriter(SecurityEventRepository securityEventRepository,
            EventEnrichmentService eventEnrichmentService,
            EventInsertRepository eventInsertRepository) {
        this.securityEventRepository = securityEventRepository;
        this.eventEnrichmentService = eventEnrichmentService;
        this.eventInsertRepository = eventInsertRepository;
    }

    @Transactional
    public void insertWithThreatScore(SecurityEvent event, SecurityEventEntity entity) {
        // pg_advisory_xact_lock returns void, so it is called in FROM to give the query a mappable result.
        entityManager.createNativeQuery(
                "SELECT 1 FROM pg_advisory_xact_lock(:namespace, hashtext(:clientIp))")
                .setParameter("namespace", REPEAT_OFFENDER_LOCK_NAMESPACE)
                .setParameter("clientIp", event.getClientIp())
                .getSingleResult();

        long previousCount = securityEventRepository.countByClientIpAndTimestampBetween(
                event.getClientIp(), event.getTimestamp().minus(REPEAT_OFFENDER_WINDOW), event.getTimestamp());
        entity.setThreatScore(eventEnrichmentService.calculateThreatScore(event, previousCount));

        eventInsertRepository.insert(entity);
    }
}