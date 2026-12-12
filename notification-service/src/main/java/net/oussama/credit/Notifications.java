package net.oussama.credit;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

@RestController
class Notifications {
    record Notification(String eventId, String reference, String status, String reason, OffsetDateTime occurredAt) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    Notifications(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @KafkaListener(topics="credit-events")
    void consume(String payload) {
        var event = json.readTree(payload);
        if (!"DECIDED".equals(event.path("type").asText())) return;
        try {
            jdbc.update("INSERT INTO notification VALUES (?,?,?,?,?,?)",
                event.required("id").asText(), event.required("ownerId").asText(),
                event.required("reference").asText(), event.required("status").asText(),
                event.required("reason").asText(), OffsetDateTime.parse(event.required("occurredAt").asText()));
        } catch (DuplicateKeyException alreadyStored) {
            // Kafka can redeliver a record after an acknowledgement failure.
        }
    }

    @GetMapping("/notifications")
    List<Notification> list(@AuthenticationPrincipal Jwt jwt) {
        return jdbc.query("""
            SELECT event_id,reference,status,reason,occurred_at FROM notification
            WHERE owner_id=? ORDER BY occurred_at DESC
            """, (row, index) -> new Notification(row.getString(1), row.getString(2), row.getString(3),
                row.getString(4), row.getObject(5, OffsetDateTime.class)), jwt.getSubject());
    }
}
