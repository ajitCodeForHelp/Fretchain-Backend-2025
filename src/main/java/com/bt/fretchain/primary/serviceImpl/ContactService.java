package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.messaging.ContactMailer;
import com.bt.fretchain.primary.dto.ContactDTO;
import com.bt.fretchain.primary.pojo.ContactMessage;
import com.bt.fretchain.primary.repository.ContactMessageRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Messages from the public website. Each one is saved, then emailed to the company mailbox in the background
 * (a slow or broken mail server never makes the visitor wait or lose the message: it stays saved with its status).
 * Spam protection: a hidden honeypot field, limits per address and per visitor, and strict checks on every field.
 */
@Service
@RequiredArgsConstructor
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);
    private static final Set<String> TYPES = Set.of("CONTACT", "QUOTE", "PARTNER", "NEWSLETTER");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE = Pattern.compile("^[0-9+()\\-\\s.]{5,40}$");
    private static final int PER_IP = 5;          // messages per 10 minutes from one visitor address
    private static final int PER_EMAIL = 3;       // messages per hour with the same email address
    private static final long TEN_MIN = 10 * 60_000L;
    private static final long HOUR = 60 * 60_000L;

    private final ContactMessageRepository repository;
    private final ContactMailer mailer;

    private final Map<String, Deque<Long>> byIp = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> byEmail = new ConcurrentHashMap<>();

    public ContactDTO.Receipt receive(ContactDTO.Request r, String ip, String userAgent) {
        ContactDTO.Receipt receipt = new ContactDTO.Receipt();
        // bots fill every field, including the hidden one: pretend it worked, save nothing, send nothing
        if (r.getWebsite() != null && !r.getWebsite().isBlank()) {
            receipt.setReference("ok");
            return receipt;
        }
        String type = r.getType() == null || r.getType().isBlank() ? "CONTACT" : r.getType().trim().toUpperCase();
        if (!TYPES.contains(type)) throw new BadRequestException("contact.invalid");
        String name = clean(r.getName());
        String email = clean(r.getEmail()).toLowerCase();
        String phone = clean(r.getPhone());
        String service = clean(r.getService());
        String message = r.getMessage() == null ? "" : r.getMessage().replace("\u0000", "").trim();
        if (name.length() < 2 || name.length() > 150) throw new BadRequestException("contact.name.invalid");
        if (email.length() > 190 || !EMAIL.matcher(email).matches()) throw new BadRequestException("contact.email.invalid");
        if (!phone.isEmpty() && !PHONE.matcher(phone).matches()) throw new BadRequestException("contact.phone.invalid");
        if (service.length() > 120) throw new BadRequestException("contact.invalid");
        if (message.length() > 3000) throw new BadRequestException("contact.message.toolong");
        if ("CONTACT".equals(type) && message.length() < 3) throw new BadRequestException("contact.message.required");
        if (tooMany(byIp, ip == null ? "?" : ip, PER_IP, TEN_MIN) || tooMany(byEmail, email, PER_EMAIL, HOUR)) {
            throw new BadRequestException("contact.ratelimit");
        }

        ContactMessage m = new ContactMessage();
        m.setType(type);
        m.setName(name);
        m.setEmail(email);
        m.setPhone(phone.isEmpty() ? null : phone);
        m.setService(service.isEmpty() ? null : service);
        m.setMessage(message.isEmpty() ? null : message);
        m.setLanguage("fr".equalsIgnoreCase(r.getLanguage()) ? "fr" : "en");
        m.setIpAddress(ip == null ? null : ip.length() > 60 ? ip.substring(0, 60) : ip);
        m.setUserAgent(userAgent == null ? null : userAgent.length() > 300 ? userAgent.substring(0, 300) : userAgent);
        m = repository.save(m);
        receipt.setReference(m.getUuid());

        final ContactMessage saved = m;
        CompletableFuture.runAsync(() -> deliver(saved));
        return receipt;
    }

    private void deliver(ContactMessage m) {
        try {
            mailer.send(m);
            m.setStatus("EMAILED");
            m.setEmailedAt(LocalDateTime.now());
            m.setEmailError(null);
        } catch (Exception e) {
            log.warn("Website message {} was saved but the email failed: {}", m.getUuid(), e.getMessage());
            m.setStatus("EMAIL_FAILED");
            String err = e.getClass().getSimpleName() + ": " + e.getMessage();
            m.setEmailError(err.length() > 500 ? err.substring(0, 500) : err);
        }
        try {
            repository.save(m);
        } catch (Exception e) {
            log.warn("Could not update the status of website message {}: {}", m.getUuid(), e.getMessage());
        }
    }

    /** Counts this call and says whether the limit is already used up. Old entries are dropped. */
    private boolean tooMany(Map<String, Deque<Long>> store, String key, int limit, long windowMs) {
        long now = System.currentTimeMillis();
        Deque<Long> q = store.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() > windowMs) q.pollFirst();
            if (q.size() >= limit) return true;
            q.addLast(now);
        }
        if (store.size() > 5000) store.entrySet().removeIf(e -> e.getValue().isEmpty());   // keep memory small
        return false;
    }

    private static String clean(String v) {
        return v == null ? "" : v.replaceAll("[\\p{Cntrl}]+", " ").trim();
    }
}
