package net.oussama.credit;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TelegramTools {
    record Code(String code, OffsetDateTime expiresAt) {}
    private final SecureRandom random = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final Credits credits;
    private final String secret;

    TelegramTools(JdbcTemplate jdbc, Credits credits, @Value("${ebank.telegram-secret}") String secret) {
        this.jdbc = jdbc;
        this.credits = credits;
        this.secret = secret;
    }

    @Transactional
    public Code issue(String owner) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        var code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var expiry = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5);
        jdbc.update("DELETE FROM telegram_codes WHERE owner_id=? OR expires_at <= CURRENT_TIMESTAMP", owner);
        jdbc.update("INSERT INTO telegram_codes VALUES (?,?,?)", hash(code), owner, expiry);
        return new Code(code, expiry);
    }

    @McpTool(name="link_telegram", description="Associate the current private Telegram account using a one-time E-Bank code")
    @Transactional
    public boolean link(String secret, long telegramId, String code) {
        authorize(secret);
        var digest = hash(code);
        var owners = jdbc.queryForList("""
            SELECT owner_id FROM telegram_codes WHERE code_hash=? AND expires_at>CURRENT_TIMESTAMP
            """, String.class, digest);
        if (owners.isEmpty() || jdbc.update(
            "DELETE FROM telegram_codes WHERE code_hash=? AND expires_at>CURRENT_TIMESTAMP", digest) != 1) return false;
        String owner = owners.getFirst();
        jdbc.update("DELETE FROM telegram_links WHERE owner_id=? OR telegram_id=?", owner, telegramId);
        jdbc.update("INSERT INTO telegram_links VALUES (?,?)", telegramId, owner);
        return true;
    }

    @McpTool(name="submit_credit", description="Submit a credit request after explicit Telegram confirmation")
    public String submit(String secret, long telegramId, String amount, int months, String attempt) {
        authorize(secret);
        return credits.submit(owner(telegramId), new Credits.Request(new BigDecimal(amount), months),
            "TELEGRAM", UUID.fromString(attempt)).reference();
    }

    @McpTool(name="track_credits", description="List the linked client's own credit requests")
    public List<Credits.Credit> track(String secret, long telegramId) {
        authorize(secret);
        return credits.own(owner(telegramId));
    }

    private String owner(long telegramId) {
        return jdbc.queryForList("SELECT owner_id FROM telegram_links WHERE telegram_id=?", String.class, telegramId)
            .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Compte Telegram non associé"));
    }

    private void authorize(String candidate) {
        if (secret.length() < 32 || candidate == null || !MessageDigest.isEqual(
            secret.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Accès MCP refusé");
        }
    }

    private String hash(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
