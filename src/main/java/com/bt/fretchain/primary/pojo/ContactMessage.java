package com.bt.fretchain.primary.pojo;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** A message sent from the public website: contact form, quote request or partner enquiry. */
@Entity
@Table(name = "contact_messages", indexes = {
        @Index(name = "idx_contact_created", columnList = "created_at"),
        @Index(name = "idx_contact_ip", columnList = "ip_address")
})
@Getter
@Setter
public class ContactMessage extends BaseEntity {

    /** CONTACT | QUOTE | PARTNER */
    @Column(nullable = false, length = 20)
    private String type;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, length = 190)
    private String email;

    @Column(length = 40)
    private String phone;

    /** Quote requests: the service asked for. */
    @Column(length = 120)
    private String service;

    @Column(columnDefinition = "TEXT")
    private String message;

    @Column(length = 10)
    private String language;

    @Column(name = "ip_address", length = 60)
    private String ipAddress;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    /** RECEIVED (saved) | EMAILED (mail accepted by the mail server) | EMAIL_FAILED */
    @Column(nullable = false, length = 20)
    private String status = "RECEIVED";

    @Column(name = "email_error", length = 500)
    private String emailError;

    @Column(name = "emailed_at")
    private LocalDateTime emailedAt;
}
