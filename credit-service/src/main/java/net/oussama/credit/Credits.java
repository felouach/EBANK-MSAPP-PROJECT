package net.oussama.credit;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
class Credits {
    record Request(BigDecimal amount, Integer months) {}
    record Decision(String status, String reason) {}
    record Credit(String reference, BigDecimal amount, int months, String channel, String status,
                  OffsetDateTime submittedAt, OffsetDateTime decidedAt, String reason) {}
    record Event(String id, String type, String reference, String ownerId, String channel,
                 String status, String reason, Instant occurredAt) {}
    record Dashboard(long pending, long accepted, long refused, Double averageDecisionSeconds) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    Credits(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public Credit submit(String owner, Request input, String channel, UUID attempt) {
        if (input == null || input.amount() == null || input.months() == null
            || input.amount().compareTo(BigDecimal.ONE) < 0
            || input.amount().compareTo(new BigDecimal("10000000")) > 0
            || input.amount().stripTrailingZeros().scale() > 2
            || input.months() < 1 || input.months() > 360) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Montant ou durée invalide");
        }
        String reference = UUID.randomUUID().toString();
        try {
            jdbc.update("""
                INSERT INTO credit(reference,owner_id,amount,months,channel,status,request_id)
                VALUES (?,?,?,?,?,'PENDING',?)
                """, reference, owner, input.amount(), input.months(), channel,
                attempt == null ? null : attempt.toString());
        } catch (DuplicateKeyException ex) {
            if (attempt == null) throw ex;
            return jdbc.query("SELECT * FROM credit WHERE request_id=? AND owner_id=?",
                    this::map, attempt.toString(), owner).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
        }
        Credit credit = own(reference, owner);
        event("CREATED", owner, credit);
        return credit;
    }

    List<Credit> own(String owner) {
        return jdbc.query("SELECT * FROM credit WHERE owner_id=? ORDER BY submitted_at DESC", this::map, owner);
    }

    Credit own(String reference, String owner) {
        return jdbc.query("SELECT * FROM credit WHERE reference=? AND owner_id=?",
                this::map, reference, owner).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    List<Credit> list(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Période invalide");
        }
        StringBuilder query = new StringBuilder("SELECT * FROM credit WHERE 1=1");
        var arguments = new java.util.ArrayList<Object>();
        if (from != null) {
            query.append(" AND submitted_at >= ?");
            arguments.add(from.atStartOfDay().atOffset(ZoneOffset.UTC));
        }
        if (to != null) {
            query.append(" AND submitted_at < ?");
            arguments.add(to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
        }
        return jdbc.query(query.append(" ORDER BY submitted_at DESC").toString(), this::map, arguments.toArray());
    }

    Dashboard dashboard(LocalDate from, LocalDate to) {
        var rows = list(from, to);
        var mean = rows.stream().filter(row -> row.decidedAt() != null)
            .mapToDouble(row -> Duration.between(row.submittedAt(), row.decidedAt()).toMillis() / 1000.0)
            .average();
        return new Dashboard(count(rows, "PENDING"), count(rows, "ACCEPTED"), count(rows, "REFUSED"),
            mean.isPresent() ? mean.getAsDouble() : null);
    }

    private long count(List<Credit> rows, String status) {
        return rows.stream().filter(row -> status.equals(row.status())).count();
    }

    @Transactional
    public Credit decide(String reference, Decision decision) {
        if (decision == null || !("ACCEPTED".equals(decision.status()) || "REFUSED".equals(decision.status()))
            || decision.reason() == null || decision.reason().isBlank() || decision.reason().length() > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Décision et motif requis");
        }
        var owners = jdbc.queryForList("SELECT owner_id FROM credit WHERE reference=?", String.class, reference);
        if (owners.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (jdbc.update("""
            UPDATE credit SET status=?, reason=?, decided_at=CURRENT_TIMESTAMP
            WHERE reference=? AND status='PENDING'
            """, decision.status(), decision.reason().strip(), reference) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Demande déjà traitée");
        }
        var credit = own(reference, owners.getFirst());
        event("DECIDED", owners.getFirst(), credit);
        return credit;
    }

    private Credit map(ResultSet row, int index) throws SQLException {
        return new Credit(row.getString("reference"), row.getBigDecimal("amount"), row.getInt("months"),
            row.getString("channel"), row.getString("status"),
            row.getObject("submitted_at", OffsetDateTime.class),
            row.getObject("decided_at", OffsetDateTime.class), row.getString("reason"));
    }

    private void event(String type, String owner, Credit credit) {
        var event = new Event(UUID.randomUUID().toString(), type, credit.reference(), owner, credit.channel(),
            credit.status(), credit.reason(), Instant.now());
        jdbc.update("INSERT INTO credit_outbox(reference,payload) VALUES (?,?)",
            credit.reference(), json.writeValueAsString(event));
    }
}
