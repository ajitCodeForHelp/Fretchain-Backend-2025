package com.bt.fretchain.primary.pojo.enums;

/** The ways a customer can pay. Orange Money and MTN MoMo pay through the customer's wallet (top-up, then the order is paid from it). */
public enum PaymentMethodType {
    CASH_ON_DELIVERY,
    WALLET,
    ORANGE_MONEY,
    MTN_MOMO
}
