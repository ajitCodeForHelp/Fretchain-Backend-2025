package com.bt.fretchain.primary.pojo.enums;

public enum PaymentStatus {
    CREATED,       // saved, not yet sent to the provider
    PENDING,       // the customer has the prompt on the phone
    SUCCESSFUL,    // confirmed by the provider: the wallet was credited
    FAILED,
    CANCELLED,     // the customer refused the prompt
    EXPIRED        // the customer did not answer in time
}
