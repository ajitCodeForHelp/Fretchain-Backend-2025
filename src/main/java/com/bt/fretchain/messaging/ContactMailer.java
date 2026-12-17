package com.bt.fretchain.messaging;

import com.bt.fretchain.primary.pojo.ContactMessage;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.util.Properties;

/**
 * Sends website messages to the company mailbox through the company's own mail server (cPanel), signed in as a
 * dedicated sender mailbox, so SPF / DKIM pass and the mail lands in the inbox. Settings come from contact.mail.*
 * (the password comes from the CONTACT_MAIL_PASSWORD environment variable, never from the repository).
 * Separate from the older Spring mail settings, which stay untouched.
 */
@Component
public class ContactMailer {

    @Value("${contact.mail.enabled:true}")
    private boolean enabled;
    @Value("${contact.mail.host:}")
    private String host;
    @Value("${contact.mail.port:465}")
    private int port;
    @Value("${contact.mail.ssl:true}")
    private boolean ssl;
    @Value("${contact.mail.username:}")
    private String username;
    @Value("${contact.mail.password:}")
    private String password;
    @Value("${contact.mail.from:}")
    private String from;
    @Value("${contact.mail.to:}")
    private String to;

    private volatile JavaMailSenderImpl sender;

    /** @return true when a mail server and a password are configured. */
    public boolean isConfigured() {
        return enabled && !host.isBlank() && !password.isBlank() && !from.isBlank() && !to.isBlank();
    }

    public void send(ContactMessage m) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("Contact mail is not configured (CONTACT_MAIL_PASSWORD missing)");
        MimeMessage mime = sender().createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(mime, false, "UTF-8");
        h.setFrom(new InternetAddress(from, "Fretchain Website"));
        h.setTo(to);
        // the visitor's address goes in Reply-To: pressing Reply answers the visitor
        h.setReplyTo(new InternetAddress(m.getEmail(), oneLine(m.getName())));
        h.setSubject("[Fretchain website] " + label(m.getType()) + " from " + oneLine(m.getName()));
        h.setText(body(m), false);
        sender().send(mime);
    }

    private JavaMailSenderImpl sender() {
        JavaMailSenderImpl s = sender;
        if (s == null) {
            synchronized (this) {
                if (sender == null) {
                    JavaMailSenderImpl n = new JavaMailSenderImpl();
                    n.setHost(host);
                    n.setPort(port);
                    n.setUsername(username);
                    n.setPassword(password);
                    n.setDefaultEncoding("UTF-8");
                    Properties p = n.getJavaMailProperties();
                    p.put("mail.smtp.auth", "true");
                    p.put("mail.smtp.connectiontimeout", "10000");
                    p.put("mail.smtp.timeout", "15000");
                    p.put("mail.smtp.writetimeout", "15000");
                    if (ssl) {
                        p.put("mail.transport.protocol", "smtps");
                        p.put("mail.smtps.ssl.enable", "true");
                        p.put("mail.smtps.auth", "true");
                        p.put("mail.smtps.connectiontimeout", "10000");
                        p.put("mail.smtps.timeout", "15000");
                        p.put("mail.smtps.writetimeout", "15000");
                        n.setProtocol("smtps");
                    } else {
                        p.put("mail.transport.protocol", "smtp");
                    }
                    sender = n;
                }
                s = sender;
            }
        }
        return s;
    }

    private static String body(ContactMessage m) {
        StringBuilder b = new StringBuilder();
        b.append("New ").append(label(m.getType()).toLowerCase()).append(" from the Fretchain website\n");
        b.append("------------------------------------------------\n");
        b.append("Name:     ").append(oneLine(m.getName())).append('\n');
        b.append("Email:    ").append(m.getEmail()).append('\n');
        if (m.getPhone() != null && !m.getPhone().isBlank()) b.append("Phone:    ").append(oneLine(m.getPhone())).append('\n');
        if (m.getService() != null && !m.getService().isBlank()) b.append("Service:  ").append(oneLine(m.getService())).append('\n');
        if (m.getLanguage() != null) b.append("Language: ").append(m.getLanguage()).append('\n');
        b.append("Received: ").append(m.getCreatedAt()).append('\n');
        b.append("Reference: ").append(m.getUuid()).append("\n\n");
        b.append(m.getMessage() == null || m.getMessage().isBlank() ? "(no message)" : m.getMessage()).append("\n\n");
        b.append("------------------------------------------------\n");
        b.append("Press Reply to answer the visitor directly.\n");
        return b.toString();
    }

    private static String label(String type) {
        if ("QUOTE".equals(type)) return "Quote request";
        if ("PARTNER".equals(type)) return "Partner enquiry";
        if ("NEWSLETTER".equals(type)) return "Newsletter sign-up";
        return "Message";
    }

    /** A value that must stay on one line (subject, names): line breaks removed, so nobody can inject mail headers. */
    private static String oneLine(String v) {
        return v == null ? "" : v.replaceAll("[\\r\\n]+", " ").trim();
    }
}
