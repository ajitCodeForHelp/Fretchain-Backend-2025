package com.bt.fretchain.primary.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** "A new order arrived" data for the web panels (popup + sound). */
public class AlertDTO {

    @Getter
    @Setter
    public static class Item {
        /** FREIGHT | SHOP | FOOD */
        private String type;
        private String uuid;
        private String orderNumber;
        /** e.g. "Container order", "Shop order", "Food order" */
        private String title;
        private String storeName;
        private String customerName;
        private BigDecimal totalAmount;
        private String status;
        /** The store accepted it by itself (auto accept turned on): nothing to do, just a heads-up. */
        private boolean autoAccepted;
        private LocalDateTime placedAt;
    }

    @Getter
    @Setter
    public static class Response {
        /** Orders placed after the `since` the caller sent (oldest first, at most 20). Empty on the first call. */
        private List<Item> items = new ArrayList<>();
        /** Orders still waiting for action (new, not accepted / no driver yet). */
        private long waiting;
        /** The caller sends this back as `since` next time. */
        private LocalDateTime serverTime = LocalDateTime.now();
    }
}
