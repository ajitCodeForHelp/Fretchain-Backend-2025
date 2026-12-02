package com.bt.fretchain.primary.pojo.enums;

/** The three balances of a wallet: usable now, waiting for validation, and already paid out. */
public enum WalletBalanceType {
    AVAILABLE,
    PENDING,
    WITHDRAWN
}
