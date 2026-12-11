package net.oussama.credit;

import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class Outbox {
    private record Pending(long id, String reference, String payload) {}
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;

    Outbox(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka) {
        this.jdbc = jdbc;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelay = 2000)
    void publish() {
        var pending = jdbc.query("""
            SELECT sequence_id, reference, payload FROM credit_outbox ORDER BY sequence_id LIMIT 50
            """, (row, index) -> new Pending(row.getLong(1), row.getString(2), row.getString(3)));
        for (Pending event : pending) {
            try {
                kafka.send("credit-events", event.reference(), event.payload()).get(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception exception) {
                LoggerFactory.getLogger(Outbox.class).warn("Publication Kafka différée : {}", exception.getClass().getSimpleName());
                return;
            }
            jdbc.update("DELETE FROM credit_outbox WHERE sequence_id=?", event.id());
        }
    }
}
