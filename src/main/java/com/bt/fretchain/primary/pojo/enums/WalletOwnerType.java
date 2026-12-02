package com.bt.fretchain.primary.pojo.enums;

/** Whose money a wallet holds. PLATFORM = Fretchain's own income, PLATFORM_TAX = VAT collected for the tax authority. */
public enum WalletOwnerType {
    CUSTOMER,
    DRIVER,
    VENDOR,          // fleet owner / transporter
    SHOP,
    RESTAURANT,
    PLATFORM,
    PLATFORM_TAX,
    /** Insurance premiums collected with freight orders, to be paid to the insurer. */
    PLATFORM_INSURANCE
}
