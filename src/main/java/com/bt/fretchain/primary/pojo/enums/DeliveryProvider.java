package com.bt.fretchain.primary.pojo.enums;

/** Who delivered an order; decides Fretchain's commission on the delivery charges. */
public enum DeliveryProvider {
    INDEPENDENT_DRIVER,     // a driver with no fleet owner: driver 70%, Fretchain 30%
    FLEET_OWNER,            // a driver of a transporter: fleet owner 80%, Fretchain 20%
    STORE_FLEET,            // a driver of the shop's / restaurant's own fleet: 90% to that fleet, Fretchain 10%
    STORE_SELF              // the store delivered it without a driver
}
