package com.example.ecommerceshop.notification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class EmailSender {
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String from;
    private final boolean configured;

    public EmailSender(ObjectProvider<JavaMailSender> mailSenderProvider,
                       @Value("${spring.mail.username:}") String username,
                       @Value("${spring.mail.password:}") String password,
                       @Value("${app.email.from:${spring.mail.username:}}") String from,
                       @Value("${spring.mail.host:}") String host) {
        this.mailSenderProvider = mailSenderProvider;
        this.from = from == null ? "" : from.trim();
        this.configured = host != null && !host.isBlank() && username != null && !username.isBlank()
                && password != null && !password.isBlank()
                && this.from.contains("@");
    }

    public boolean isConfigured() {
        return configured;
    }

    public void sendText(String to, String subject, String body) {
        send(to, subject, escape(body).replace("\n", "<br>"));
    }

    public void sendHtml(String to, String subject, String html) {
        send(to, subject, html);
    }

    private void send(String to, String subject, String html) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (!configured || mailSender == null) throw new IllegalStateException("SMTP email is not configured.");
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
        } catch (MessagingException failure) {
            throw new IllegalStateException("Unable to create notification email.", failure);
        }
    }

    private String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
