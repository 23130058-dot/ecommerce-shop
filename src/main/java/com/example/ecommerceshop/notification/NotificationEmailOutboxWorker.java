package com.example.ecommerceshop.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
public class NotificationEmailOutboxWorker {
    private static final Logger log = LoggerFactory.getLogger(NotificationEmailOutboxWorker.class);
    private final JdbcTemplate jdbc;
    private final EmailSender emailSender;
    private final String frontendBaseUrl;

    public NotificationEmailOutboxWorker(JdbcTemplate jdbc, EmailSender emailSender,
                                         @Value("${app.email.frontend-base-url:http://localhost:5173}") String frontendBaseUrl) {
        this.jdbc = jdbc;
        this.emailSender = emailSender;
        this.frontendBaseUrl = frontendBaseUrl == null ? "" : frontendBaseUrl.replaceAll("/+$", "");
    }

    @Scheduled(fixedDelayString = "${app.email.outbox-poll-interval:30000}")
    @Transactional
    public void deliverPendingEmails() {
        if (!emailSender.isConfigured()) return;
        List<OutboxEmail> batch = jdbc.query("""
                SELECT id,recipient,title,message,target_url FROM notification_email_outbox
                WHERE status IN ('PENDING','PROCESSING') AND next_attempt_at<=CURRENT_TIMESTAMP
                ORDER BY id LIMIT 20 FOR UPDATE SKIP LOCKED
                """, (rs, row) -> new OutboxEmail(rs.getLong("id"), rs.getString("recipient"),
                rs.getString("title"), rs.getString("message"), rs.getString("target_url")));

        for (OutboxEmail email : batch) {
            jdbc.update("UPDATE notification_email_outbox SET status='PROCESSING' WHERE id=?", email.id());
            try {
                emailSender.sendHtml(email.recipient(), email.title(), render(email));
                jdbc.update("""
                        UPDATE notification_email_outbox SET status='SENT',sent_at=CURRENT_TIMESTAMP,last_error=NULL
                        WHERE id=?
                        """, email.id());
            } catch (RuntimeException failure) {
                log.warn("Notification email delivery failed for outbox entry {}.", email.id());
                jdbc.update("""
                        UPDATE notification_email_outbox
                        SET attempts=attempts+1,
                            status=CASE WHEN attempts+1>=5 THEN 'FAILED' ELSE 'PENDING' END,
                            next_attempt_at=CURRENT_TIMESTAMP + (LEAST(POWER(2,attempts+1)::integer,60) * INTERVAL '1 minute'),
                            last_error=?
                        WHERE id=?
                        """, shorten(failure.getMessage()), email.id());
            }
        }
    }

    private String render(OutboxEmail email) {
        String link = safeLink(email.targetUrl());
        return "<div style=\"font-family:Arial,sans-serif;color:#172033;line-height:1.6;max-width:600px;margin:auto\">"
                + "<div style=\"background:#ff5500;color:white;padding:18px 24px;font-size:20px;font-weight:bold\">LensRent</div>"
                + "<div style=\"padding:24px;border:1px solid #e5e7eb;border-top:0\"><h2 style=\"margin:0 0 12px\">"
                + escape(email.title()) + "</h2><p style=\"margin:0 0 20px\">" + escape(email.message()).replace("\n", "<br>") + "</p>"
                + (link.isEmpty() ? "" : "<a href=\"" + escape(link) + "\" style=\"display:inline-block;background:#ff5500;color:#fff;text-decoration:none;padding:10px 16px;border-radius:8px;font-weight:bold\">Mở LensRent</a>")
                + "<p style=\"color:#64748b;font-size:12px;margin-top:28px\">Bạn nhận email này vì đã bật thông báo email trong tài khoản LensRent.</p></div></div>";
    }

    private String safeLink(String target) {
        if (target == null || !target.startsWith("/") || target.startsWith("//") || target.contains("\\")) return "";
        return frontendBaseUrl + target;
    }

    private String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String shorten(String value) {
        if (value == null || value.isBlank()) return "Email delivery failed.";
        return value.substring(0, Math.min(500, value.length()));
    }

    private record OutboxEmail(long id, String recipient, String title, String message, String targetUrl) {}
}
