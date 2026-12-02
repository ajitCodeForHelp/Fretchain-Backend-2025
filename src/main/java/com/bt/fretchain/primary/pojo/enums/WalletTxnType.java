package com.bt.fretchain.primary.pojo.enums;

public enum WalletTxnType {
    TOPUP,                  // customer adds money
    ORDER_PAYMENT,          // customer pays an order from the wallet
    REFUND,
    EARNING,                // store / driver / fleet owner share of a completed order
    COMMISSION,             // Fretchain's commission (platform wallet)
    VAT,                    // VAT collected (tax wallet)
    COUPON_COST,            // the part of a coupon Fretchain pays (platform wallet)
    COD_COLLECTED,          // cash a driver collected from the customer and owes
    CASH_SETTLEMENT,        // cash handed over / adjustment recorded by the admin
    RELEASE,                // pending money became available
    WITHDRAWAL_REQUEST,     // money held for a withdrawal
    WITHDRAWAL_PAID,
    WITHDRAWAL_REJECTED,    // held money returned
    ADJUSTMENT
}
