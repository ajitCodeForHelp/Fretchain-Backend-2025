package com.bt.fretchain.primary.dto;

import lombok.Getter;
import lombok.Setter;

/** What the public website sends from its contact / quote / partner forms. */
public class ContactDTO {

    @Getter
    @Setter
    public static class Request {
        /** CONTACT (default) | QUOTE | PARTNER | NEWSLETTER */
        private String type;
        private String name;
        private String email;
        private String phone;
        private String service;
        private String message;
        /** en | fr */
        private String language;
        /** Honeypot: a hidden field real visitors never fill. Bots do, and are silently dropped. */
        private String website;
    }

    @Getter
    @Setter
    public static class Receipt {
        private String reference;
    }
}
