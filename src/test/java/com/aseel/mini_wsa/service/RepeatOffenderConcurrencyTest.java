package com.aseel.mini_wsa.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.aseel.mini_wsa.dto.IngestionResponse;
import com.aseel.mini_wsa.entity.SecurityEventEntity;
import com.aseel.mini_wsa.repository.SecurityEventRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Concurrent ingestion of events from the same IP must still score each event
 * against all events stored before it. Requests run on separate threads, so this
 * test is not @Transactional: events are committed and deleted after each test.
 */
@SpringBootTest
@ActiveProfiles("test")
class RepeatOffenderConcurrencyTest {

    private static final int EVENT_COUNT = 8;
    private static final String TIMESTAMP = "2045-02-01T10:00:00Z";
    // LOW (10) + MONITOR (0) + non-sensitive path (0); the repeat-offender bonus adds 15.
    private static final int BASE_SCORE = 10;
    private static final int SCORE_WITH_BONUS = 25;

    @Autowired
    private EventIngestionService eventIngestionService;

    @Autowired
    private SecurityEventRepository repository;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final List<String> eventIds = new ArrayList<>();
    private String clientIp;

    @BeforeEach
    void newClientIp() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        clientIp = "10.99." + random.nextInt(256) + "." + random.nextInt(256);
    }

    @AfterEach
    void deleteEvents() {
        repository.deleteAllById(eventIds);
    }

    @Test
    void concurrentEventsFromSameIpEachSeeAllEarlierEvents() throws Exception {
        for (int i = 0; i < EVENT_COUNT; i++) {
            eventIds.add("concurrency-" + UUID.randomUUID());
        }

        ExecutorService executor = Executors.newFixedThreadPool(EVENT_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<IngestionResponse>> futures = new ArrayList<>();
        try {
            for (String eventId : eventIds) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return eventIngestionService.ingest(event(eventId));
                }));
            }

            start.countDown(); // release all threads at once

            for (Future<IngestionResponse> future : futures) {
                assertEquals(1, future.get(30, TimeUnit.SECONDS).getCreated());
            }
        } finally {
            executor.shutdownNow();
        }

        List<Integer> scores = repository.findAllById(eventIds).stream()
                .map(SecurityEventEntity::getThreatScore)
                .sorted()
                .toList();

        // Serialized, the events see 0..7 earlier events; only those seeing 5, 6 and 7 get the bonus.
        List<Integer> expected = new ArrayList<>();
        for (int seen = 0; seen < EVENT_COUNT; seen++) {
            expected.add(seen >= 5 ? SCORE_WITH_BONUS : BASE_SCORE);
        }
        assertEquals(expected, scores, "Threat scores of " + EVENT_COUNT + " concurrent events from " + clientIp);
    }

    private JsonNode event(String eventId) {
        return objectMapper.readTree("""
                {
                  "eventId": "%s",
                  "timestamp": "%s",
                  "configId": 1,
                  "clientIp": "%s",
                  "path": "/products",
                  "action": "MONITOR",
                  "rule": { "severity": "LOW", "category": "BOT" }
                }
                """.formatted(eventId, TIMESTAMP, clientIp));
    }
}