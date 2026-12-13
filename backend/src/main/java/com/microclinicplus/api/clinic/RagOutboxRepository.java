package com.microclinicplus.api.clinic;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RagOutboxRepository {

    private static final String CLAIM_NEXT_EVENT = """
            WITH candidate AS (
                SELECT current_event.id
                FROM rag_outbox_events AS current_event
                WHERE ((current_event.status = 'PENDING'
                        AND current_event.next_retry_at <= CURRENT_TIMESTAMP)
                    OR (current_event.status = 'PROCESSING'
                        AND current_event.updated_at <= CURRENT_TIMESTAMP - INTERVAL '15 minutes'))
                  AND NOT EXISTS (
                      SELECT 1
                      FROM rag_outbox_events AS earlier_event
                      WHERE earlier_event.aggregate_type = current_event.aggregate_type
                        AND earlier_event.aggregate_id = current_event.aggregate_id
                        AND (earlier_event.created_at, earlier_event.id)
                            < (current_event.created_at, current_event.id)
                        AND earlier_event.status IN ('PENDING', 'PROCESSING')
                  )
                ORDER BY current_event.created_at, current_event.id
                LIMIT 1
                FOR UPDATE OF current_event SKIP LOCKED
            )
            UPDATE rag_outbox_events AS event
            SET status = 'PROCESSING', updated_at = CURRENT_TIMESTAMP
            FROM candidate
            WHERE event.id = candidate.id
            RETURNING event.id, event.aggregate_type, event.aggregate_id, event.payload,
                      event.attempt_count, event.max_attempts
            """;

    private final JdbcTemplate jdbc;

    public RagOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(UUID id, String aggregateType, String aggregateId, String payload) {
        jdbc.update("""
                INSERT INTO rag_outbox_events (
                    id, aggregate_type, aggregate_id, payload, status, attempt_count, max_attempts,
                    next_retry_at, created_at, updated_at
                ) VALUES (?, ?, ?, ?, 'PENDING', 0, 5, clock_timestamp(), clock_timestamp(), clock_timestamp())
                """, id, aggregateType, aggregateId, payload);
    }

    @Transactional
    public Optional<RagOutboxEvent> claimNextEvent() {
        List<RagOutboxEvent> events = jdbc.query(CLAIM_NEXT_EVENT, (rs, row) -> new RagOutboxEvent(
                rs.getObject("id", UUID.class),
                rs.getString("aggregate_type"),
                rs.getString("aggregate_id"),
                rs.getString("payload"),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts")));
        return events.stream().findFirst();
    }

    @Transactional
    public void markCompleted(UUID id) {
        int updated = jdbc.update("""
                UPDATE rag_outbox_events
                SET status = 'COMPLETED', last_error = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PROCESSING'
                """, id);
        requireOneUpdatedRow(id, updated);
    }

    @Transactional
    public void recordFailure(
            UUID id,
            int attemptCount,
            String lastError,
            Instant nextRetryAt,
            boolean deadLetter) {
        Timestamp retryTimestamp = nextRetryAt == null ? null : Timestamp.from(nextRetryAt);
        int updated = jdbc.update("""
                UPDATE rag_outbox_events
                SET status = ?, attempt_count = ?, last_error = ?, next_retry_at = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PROCESSING'
                """, deadLetter ? "FAILED_DLQ" : "PENDING", attemptCount, lastError,
                retryTimestamp, id);
        requireOneUpdatedRow(id, updated);
    }

    private void requireOneUpdatedRow(UUID id, int updated) {
        if (updated != 1) {
            throw new IllegalStateException("Outbox event is no longer processing: " + id);
        }
    }
}