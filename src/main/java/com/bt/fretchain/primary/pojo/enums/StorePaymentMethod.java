package com.bt.fretchain.primary.pojo.enums;

public enum StorePaymentMethod {
    CASH_ON_DELIVERY,
    /** Fully paid from the customer's wallet. */
    WALLET,
    /** Part from the wallet, the rest in cash on delivery. */
    WALLET_PLUS_CASH
}
