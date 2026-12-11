package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.primary.finance.FinanceCalculator;
import com.bt.fretchain.primary.finance.FreightPriceCalculator;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.*;
import com.bt.fretchain.primary.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.bt.fretchain.primary.finance.FinanceCalculator.percentOf;
import static com.bt.fretchain.primary.finance.FinanceCalculator.xaf;

/**
 * Money of freight orders:
 *  - payment: from the customer's wallet (all or part) at placement, the rest in cash to the driver on delivery;
 *  - waiting time: measured from the driver's arrival and departure at the pickup and at each drop, charged beyond the free period;
 *  - settlement at delivery: Fretchain's commission on every taxable line, the rest to the driver (or the fleet owner), VAT to the tax
 *    account and the insurance premium to its own account; the cash the driver took is owed by him (see StoreFinanceService);
 *  - refund of the wallet part when the order is cancelled.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FreightFinanceService {

    private final FreightOrderChargeRepository charges;
    private final FreightOrderPricingRepository pricings;
    private final FreightOrderStatusLogRepository statusLogs;
    private final OrderFinancialRepository financials;
    private final VendorMasterRepository vendorRepository;
    private final SystemPricingRepository systemPricingRepository;
    private final FreightPricingService pricing;
    private final FinanceSettingService settings;
    private final WalletService wallets;
    private final PaymentMethodService paymentMethods;
    private final FreightCouponService coupons;
    private final FleetDriverLedgerService fleetLedger;
    private final OrderNotifier notifier;
    private final com.bt.fretchain.primary.service.DriverNotificationService driverPush;

    /** What waiting cost at each place, from the measured times. */
    public record Waiting(int pickupMinutes, BigDecimal pickupCharge, int deliveryMinutes, BigDecimal deliveryCharge, BigDecimal vat) {
        public BigDecimal charges() {
            return pickupCharge.add(deliveryCharge);
        }

        public BigDecimal total() {
            return charges().add(vat);
        }
    }

    // ---------------------------------------------------------------- payment at placement

    /** Pays from the wallet what it can cover (never more than the total). The rest stays cash on delivery. */
    @Transactional
    public void payFromWallet(FreightOrder o, SystemUser customer, boolean useWallet) {
        snapshot(o);
        BigDecimal wantWallet = BigDecimal.ZERO;
        if (useWallet && o.getTotalAmount() != null && o.getTotalAmount().signum() > 0) {
            wantWallet = wallets.availableOf(WalletOwnerType.CUSTOMER, customer.getRecordId()).setScale(0, java.math.RoundingMode.DOWN).max(BigDecimal.ZERO).min(o.getTotalAmount());
        }
        BigDecimal total = o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount();
        paymentMethods.assertPlaceable(com.bt.fretchain.primary.pojo.enums.PaymentOrderType.FREIGHT, wantWallet, total.subtract(wantWallet));
        if (!useWallet || o.getTotalAmount() == null || o.getTotalAmount().signum() <= 0) return;
        BigDecimal balance = wallets.availableOf(WalletOwnerType.CUSTOMER, customer.getRecordId()).setScale(0, java.math.RoundingMode.DOWN);
        BigDecimal applied = balance.min(o.getTotalAmount());
        if (applied.signum() <= 0) return;
        Wallet w = wallets.wallet(WalletOwnerType.CUSTOMER, customer.getRecordId(), customer.getUuid(), customer.getFullName());
        wallets.post(w, WalletTxnType.ORDER_PAYMENT, false, WalletBalanceType.AVAILABLE, applied, "ORDER_PAYMENT",
                new WalletService.OrderRef("FREIGHT", o.getUuid(), o.getOrderNumber()), "Payment of " + o.getOrderNumber(),
                "pay:FREIGHT:" + o.getUuid(), null, null, customer.getFullName(), false);
        o.setWalletPaid(applied);
        o.setPaymentMethod(applied.compareTo(o.getTotalAmount()) >= 0 ? StorePaymentMethod.WALLET : StorePaymentMethod.WALLET_PLUS_CASH);
    }

    /** A multi-trip order that ended with every trip cancelled: its coupon goes back (the trips refunded their own wallet shares). */
    @Transactional
    public void releaseCoupon(FreightOrder o) {
        coupons.release(o);
    }

    // ---------------------------------------------------------------- cancellation

    /**
     * What it costs the customer to cancel right now. Standard for ride / delivery platforms: free until a driver is assigned,
     * free for a few minutes after, a small flat fee while the driver is on the way, a share of the fare once the driver is at the
     * pickup, and no cancelling in the app once loading has started (support decides). A scheduled order far from its pickup time
     * stays free. The amounts are the admin's (Freight rates).
     */
    public record CancelQuote(boolean allowed, BigDecimal fee, String stage) { }

    @Transactional(readOnly = true)
    public CancelQuote cancelQuote(FreightOrder o) {
        OrderStatus s = o.getOrderStatus();
        if (o.getDriver() == null) {
            return new CancelQuote(s == OrderStatus.PLACED || s == OrderStatus.DRIVER_REQUESTED, BigDecimal.ZERO, "NO_DRIVER");
        }
        if (s != OrderStatus.ACCEPTED && s != OrderStatus.PICKUP_STARTED && s != OrderStatus.PICKUP_ARRIVED) {
            return new CancelQuote(false, BigDecimal.ZERO, "IN_PROGRESS");
        }
        FreightPricingService.CancelRules r = pricing.cancelRules();
        LocalDateTime now = LocalDateTime.now();
        if (o.getPickupType() == PickupType.SCHEDULED && o.getPickupDateTime() != null
                && o.getPickupDateTime().isAfter(now.plusHours(r.freeScheduledHours()))) {
            return new CancelQuote(true, BigDecimal.ZERO, "SCHEDULED_FAR");
        }
        BigDecimal total = nz(o.getTotalAmount());
        BigDecimal fee;
        String stage;
        if (s == OrderStatus.ACCEPTED) {
            LocalDateTime accepted = statusLogs.findByFreightOrderOrderByStatusTimeAsc(o).stream()
                    .filter(l -> l.getOrderStatus() == OrderStatus.ACCEPTED && l.getStatusTime() != null)
                    .map(FreightOrderStatusLog::getStatusTime).reduce((x, y) -> y).orElse(now);
            if (!accepted.plusMinutes(r.freeMinutes()).isBefore(now)) return new CancelQuote(true, BigDecimal.ZERO, "FREE_WINDOW");
            fee = r.feeAssigned();
            stage = "ASSIGNED";
        } else if (s == OrderStatus.PICKUP_STARTED) {
            fee = r.feeOnTheWay();
            stage = "ON_THE_WAY";
        } else {
            fee = r.feeOnTheWay().max(percentOf(total, r.feeAtPickupPercent()));
            stage = "AT_PICKUP";
        }
        return new CancelQuote(true, xaf(fee.max(BigDecimal.ZERO).min(total)), stage);
    }

    /** What a cancellation did to the money: the fee kept, what went back to the wallet, what the wallet could not cover. */
    public record CancelOutcome(BigDecimal fee, BigDecimal refunded, BigDecimal unpaid) { }

    /** The wallet part goes back when the order is cancelled (once: the refund has its own idempotency key). */
    @Transactional
    public void refundWallet(FreightOrder o) {
        cancelOrder(o, BigDecimal.ZERO);
    }

    /**
     * Cancels the money side of an order: the coupon and the wallet payment go back, less the cancellation fee when there is one.
     * The fee is taken from what the customer paid, then from the wallet balance; the part nobody could collect is recorded on the
     * order as owed. A collected fee is paid to the driver (or fleet owner) less Fretchain's commission. The driver is told.
     */
    @Transactional
    public CancelOutcome cancelOrder(FreightOrder o, BigDecimal requestedFee) {
        coupons.release(o);
        SystemUser c = o.getCustomer();
        BigDecimal paid = nz(o.getWalletPaid());
        BigDecimal fee = o.getDriver() == null || requestedFee == null ? BigDecimal.ZERO
                : xaf(requestedFee).max(BigDecimal.ZERO).min(nz(o.getTotalAmount()));
        WalletService.OrderRef ref = new WalletService.OrderRef("FREIGHT", o.getUuid(), o.getOrderNumber());
        BigDecimal fromPaid = fee.min(paid);
        BigDecimal takenExtra = BigDecimal.ZERO;
        if (c != null && fee.subtract(fromPaid).signum() > 0) {
            BigDecimal avail = wallets.availableOf(WalletOwnerType.CUSTOMER, c.getRecordId()).setScale(0, java.math.RoundingMode.DOWN).max(BigDecimal.ZERO);
            takenExtra = fee.subtract(fromPaid).min(avail);
            if (takenExtra.signum() > 0) {
                Wallet w = wallets.wallet(WalletOwnerType.CUSTOMER, c.getRecordId(), c.getUuid(), c.getFullName());
                wallets.post(w, WalletTxnType.ORDER_PAYMENT, false, WalletBalanceType.AVAILABLE, takenExtra, "CANCELLATION_FEE", ref,
                        "Cancellation fee " + o.getOrderNumber(), "cancelfee:FREIGHT:" + o.getUuid(), null, null, "System", false);
            }
        }
        BigDecimal collected = fromPaid.add(takenExtra);
        BigDecimal unpaid = fee.subtract(collected);
        BigDecimal refund = paid.subtract(fromPaid);
        if (refund.signum() > 0 && c != null) {
            Wallet w = wallets.wallet(WalletOwnerType.CUSTOMER, c.getRecordId(), c.getUuid(), c.getFullName());
            wallets.post(w, WalletTxnType.REFUND, true, WalletBalanceType.AVAILABLE, refund, "REFUND", ref, "Refund of " + o.getOrderNumber(),
                    "refund:FREIGHT:" + o.getUuid(), null, null, "System", false);
        }
        if (collected.signum() > 0) payOutCancellationFee(o, collected, ref);
        if (fee.signum() > 0 || o.getCancellationFee() != null) {
            o.setCancellationFee(collected);
            o.setCancellationFeeUnpaid(unpaid.signum() > 0 ? unpaid : null);
        }
        if (c != null && (refund.signum() > 0 || fee.signum() > 0)) {
            notifier.refund(c, o.getOrderNumber(), "FREIGHT", o.getUuid(), collected, refund, unpaid);
        }
        if (o.getDriver() != null) driverPush.sendOrderCancelled(o.getDriver(), o.getOrderNumber(), "FREIGHT", o.getUuid());
        return new CancelOutcome(collected, refund, unpaid.max(BigDecimal.ZERO));
    }

    /** The collected cancellation fee: the driver (or fleet owner) gets it less Fretchain's commission, the same split as a delivery. */
    private void payOutCancellationFee(FreightOrder o, BigDecimal collected, WalletService.OrderRef ref) {
        Driver driver = o.getDriver();
        OrderFinancial f = snapshot(o);
        BigDecimal pct = nz(f.getFreightCommissionPercent());
        Wallet providerWallet;
        if (driver == null) {
            providerWallet = wallets.platform();
        } else if (driver.getVendor() == null) {
            providerWallet = wallets.wallet(WalletOwnerType.DRIVER, driver.getRecordId(), driver.getUuid(), driver.getFullName());
        } else {
            SystemUser v = driver.getVendor();
            BigDecimal custom = vendorRepository.findByUser_RecordIdAndDeletedFalse(v.getRecordId()).map(VendorMaster::getCommissionPercentage).orElse(null);
            if (custom != null) pct = custom;
            providerWallet = wallets.wallet(WalletOwnerType.VENDOR, v.getRecordId(), v.getUuid(), v.getFullName());
        }
        FinanceCalculator.DeliverySplit split = FinanceCalculator.deliverySplit(collected, pct);
        String key = "cancelfee-payout:FREIGHT:" + o.getUuid();
        int hold = f.getHoldHours() == null ? 0 : f.getHoldHours();
        wallets.earn(providerWallet, split.earning(), WalletTxnType.EARNING, "FREIGHT_CANCELLATION_FEE", ref,
                "Cancellation fee " + o.getOrderNumber() + " (Fretchain commission " + pct.stripTrailingZeros().toPlainString() + "%)", key + ":earning", hold);
        wallets.earn(wallets.platform(), split.commission(), WalletTxnType.COMMISSION, "FREIGHT_CANCELLATION_COMMISSION", ref,
                "Cancellation fee commission " + o.getOrderNumber(), key + ":commission", 0);
    }

    // ---------------------------------------------------------------- waiting time

    /** Waiting charged so far, from the arrival / departure times in the order's history. */
    @Transactional(readOnly = true)
    public Waiting waiting(FreightOrder o) {
        FreightPricingSetting r = pricing.rules();
        List<FreightOrderStatusLog> logs = statusLogs.findByFreightOrderOrderByStatusTimeAsc(o);
        int pickupMin = 0;
        int deliveryMin = 0;
        BigDecimal pickupCharge = BigDecimal.ZERO;
        BigDecimal deliveryCharge = BigDecimal.ZERO;
        LocalDateTime arrivedPickup = null;
        LocalDateTime arrivedDrop = null;
        boolean pickupDone = false;
        for (FreightOrderStatusLog l : logs) {
            if (l.getStatusTime() == null || l.getOrderStatus() == null) continue;
            switch (l.getOrderStatus()) {
                case PICKUP_ARRIVED -> { if (!pickupDone && arrivedPickup == null) arrivedPickup = l.getStatusTime(); }
                case IN_TRANSIT -> {
                    if (!pickupDone && arrivedPickup != null) {          // the driver left the pickup
                        int m = minutes(arrivedPickup, l.getStatusTime());
                        pickupMin = m;
                        pickupCharge = FreightPriceCalculator.waiting(m, r.getPickupFreeMinutes(), r.getPickupWaitingPerMinute(), r.getWaitingMaxMinutes());
                        pickupDone = true;
                    }
                }
                case DROP_ARRIVED -> arrivedDrop = l.getStatusTime();
                case UNLOADING_COMPLETED -> {
                    if (arrivedDrop != null) {                           // the driver is done at this drop
                        int m = minutes(arrivedDrop, l.getStatusTime());
                        deliveryMin += m;
                        deliveryCharge = deliveryCharge.add(FreightPriceCalculator.waiting(m, r.getDeliveryFreeMinutes(), r.getDeliveryWaitingPerMinute(), r.getWaitingMaxMinutes()));
                        arrivedDrop = null;
                    }
                }
                default -> { }
            }
        }
        BigDecimal vat = percentOf(pickupCharge.add(deliveryCharge), vatPercent());
        return new Waiting(pickupMin, pickupCharge, deliveryMin, deliveryCharge, vat);
    }

    /** What the driver must collect in cash if the order were delivered now: total + waiting - what the wallet already paid. */
    @Transactional(readOnly = true)
    public BigDecimal cashDue(FreightOrder o) {
        if (o.getTotalAmount() == null) return BigDecimal.ZERO;
        BigDecimal total = o.getTotalAmount().add(waiting(o).total());
        BigDecimal paid = o.getWalletPaid() == null ? BigDecimal.ZERO : o.getWalletPaid();
        return total.subtract(paid).max(BigDecimal.ZERO);
    }

    // ---------------------------------------------------------------- delivered: waiting lines + settlement

    @Transactional
    public void onDelivered(FreightOrder o) {
        OrderFinancial f = snapshot(o);
        if (Boolean.TRUE.equals(f.getSettled())) return;

        // ---- waiting time becomes part of the bill
        Waiting w = waiting(o);
        if (w.charges().signum() > 0 && charges.findByFreightOrder_RecordIdOrderBySortOrderAscRecordIdAsc(o.getRecordId()).stream().noneMatch(c -> Boolean.TRUE.equals(c.getActual()))) {
            int order = 100;
            if (w.pickupCharge().signum() > 0) addActual(o, "WAITING_PICKUP", "Waiting at pickup (" + w.pickupMinutes() + " min)", w.pickupCharge(), order++);
            if (w.deliveryCharge().signum() > 0) addActual(o, "WAITING_DELIVERY", "Waiting at delivery (" + w.deliveryMinutes() + " min)", w.deliveryCharge(), order++);
            o.setTotalAmount(o.getTotalAmount().add(w.total()));
            pricings.findByFreightOrder(o).ifPresent(p -> {
                p.setWaitingCharges(w.charges());
                p.setTaxAmount(p.getTaxAmount().add(w.vat()));
                p.setSubTotal(p.getSubTotal().add(w.charges()));
                p.setTotalAmount(o.getTotalAmount());
                pricings.save(p);
            });
        }

        // ---- the shares
        List<FreightOrderCharge> lines = charges.findByFreightOrder_RecordIdOrderBySortOrderAscRecordIdAsc(o.getRecordId());
        BigDecimal commissionable = BigDecimal.ZERO;
        BigDecimal insurance = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        for (FreightOrderCharge c : lines) {
            if ("INSURANCE".equals(c.getCode())) insurance = insurance.add(c.getAmount());
            else if ("COUPON".equals(c.getCode())) discount = discount.add(c.getAmount().negate());
            else if (Boolean.TRUE.equals(c.getTaxable())) commissionable = commissionable.add(c.getAmount());
        }
        // VAT is what the customer was billed (order total minus the lines), so the books always match the bill
        BigDecimal vat = o.getTotalAmount().subtract(commissionable).subtract(insurance).add(discount).max(BigDecimal.ZERO);
        Driver driver = o.getDriver();
        BigDecimal pct = nz(f.getFreightCommissionPercent());
        Wallet providerWallet;
        DeliveryProvider provider;
        if (driver == null) {
            provider = DeliveryProvider.STORE_SELF;
            providerWallet = wallets.platform();                       // no driver: nothing can be paid out (should not happen)
        } else if (driver.getVendor() == null) {
            provider = DeliveryProvider.INDEPENDENT_DRIVER;
            providerWallet = wallets.wallet(WalletOwnerType.DRIVER, driver.getRecordId(), driver.getUuid(), driver.getFullName());
        } else {
            provider = DeliveryProvider.FLEET_OWNER;
            SystemUser v = driver.getVendor();
            BigDecimal custom = vendorRepository.findByUser_RecordIdAndDeletedFalse(v.getRecordId()).map(VendorMaster::getCommissionPercentage).orElse(null);
            if (custom != null) pct = custom;
            providerWallet = wallets.wallet(WalletOwnerType.VENDOR, v.getRecordId(), v.getUuid(), v.getFullName());
        }
        FinanceCalculator.DeliverySplit split = FinanceCalculator.deliverySplit(commissionable, pct);
        BigDecimal grand = o.getTotalAmount();   // what the customer was billed (after the coupon)

        String key = "settle:FREIGHT:" + o.getUuid();
        WalletService.OrderRef ref = new WalletService.OrderRef("FREIGHT", o.getUuid(), o.getOrderNumber());
        int hold = f.getHoldHours() == null ? 0 : f.getHoldHours();
        wallets.earn(providerWallet, split.earning(), WalletTxnType.EARNING, "FREIGHT_" + provider.name(), ref,
                "Freight " + o.getOrderNumber() + " (Fretchain commission " + pct.stripTrailingZeros().toPlainString() + "%)", key + ":earning", hold);
        wallets.earn(wallets.platform(), split.commission(), WalletTxnType.COMMISSION, "FREIGHT_COMMISSION", ref, "Freight commission " + o.getOrderNumber(), key + ":commission", 0);
        if (discount.signum() > 0) {
            // the coupon is Fretchain's cost: the driver / fleet owner is paid as if there were no coupon
            wallets.post(wallets.platform(), WalletTxnType.COUPON_COST, false, WalletBalanceType.AVAILABLE, discount, "COUPON_COST", ref,
                    "Coupon paid by Fretchain " + o.getOrderNumber(), key + ":coupon", null, null, "System", true);
        }
        wallets.earn(wallets.tax(), vat, WalletTxnType.VAT, "VAT", ref, "VAT " + o.getOrderNumber(), key + ":vat", 0);
        Wallet ins = wallets.wallet(WalletOwnerType.PLATFORM_INSURANCE, 0L, null, "Insurance premiums");
        wallets.earn(ins, insurance, WalletTxnType.EARNING, "INSURANCE_PREMIUM", ref, "Insurance premium " + o.getOrderNumber(), key + ":insurance", 0);

        // ---- the driver (or fleet owner) took the cash part: he owes it
        BigDecimal cash = grand.subtract(o.getWalletPaid() == null ? BigDecimal.ZERO : o.getWalletPaid());
        f.setCashCollected(cash.max(BigDecimal.ZERO));
        if (cash.signum() > 0 && o.getPaymentMethod() != StorePaymentMethod.WALLET && driver != null) {
            wallets.post(providerWallet, WalletTxnType.COD_COLLECTED, false, WalletBalanceType.AVAILABLE, cash, "COD", ref,
                    "Cash collected on delivery " + o.getOrderNumber(), key + ":cod", null, null, "System", true);
        }

        f.setItemTotal(BigDecimal.ZERO);
        f.setDeliveryFee(commissionable);
        f.setVatAmount(vat);
        f.setCouponDiscount(discount);
        f.setCouponPlatformBorne(discount);
        f.setGrandTotal(grand);
        f.setDeliveryProvider(provider);
        f.setDeliveryCommissionPercent(pct);
        f.setDeliveryCommission(split.commission());
        f.setDeliveryEarning(split.earning());
        f.setSettled(true);
        f.setSettledAt(LocalDateTime.now());
        financials.save(f);
        if (driver != null && driver.getVendor() != null) {
            fleetLedger.onTripSettled(driver, "FREIGHT", o.getUuid(), o.getOrderNumber(), split.earning(),
                    o.getPaymentMethod() != StorePaymentMethod.WALLET ? cash : BigDecimal.ZERO);
        }
        log.info("Settled freight order {}: provider {} ({}), commission {}, VAT {}, insurance {}", o.getOrderNumber(), split.earning(), provider, split.commission(), vat, insurance);
    }

    // ---------------------------------------------------------------- helpers

    /** The order's money and the rules in force, frozen once (at placement). */
    @Transactional
    public OrderFinancial snapshot(FreightOrder o) {
        OrderFinancial existing = financials.findByOrderTypeAndOrderUuid("FREIGHT", o.getUuid()).orElse(null);
        if (existing != null) return existing;
        FinanceSetting s = settings.current();
        OrderFinancial f = new OrderFinancial();
        f.setOrderType("FREIGHT");
        f.setOrderUuid(o.getUuid());
        f.setOrderNumber(o.getOrderNumber());
        f.setVatPercent(vatPercent());
        f.setGrandTotal(o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount());
        f.setFreightCommissionPercent(s.getFreightCommissionPercent());
        f.setHoldHours(s.getSettlementHoldHours() == null ? 0 : s.getSettlementHoldHours());
        return financials.save(f);
    }

    private void addActual(FreightOrder o, String code, String label, BigDecimal amount, int order) {
        FreightOrderCharge c = new FreightOrderCharge();
        c.setFreightOrder(o);
        c.setCode(code);
        c.setLabel(label);
        c.setQuantity(BigDecimal.ONE);
        c.setUnitPrice(amount);
        c.setAmount(amount);
        c.setTaxable(true);
        c.setActual(true);
        c.setSortOrder(order);
        charges.save(c);
    }

    private BigDecimal vatPercent() {
        BigDecimal v = systemPricingRepository.findTopByOrderByRecordIdAsc().map(SystemPricing::getTaxPercentage).orElse(null);
        return v == null ? BigDecimal.ZERO : v;
    }

    private static int minutes(LocalDateTime from, LocalDateTime to) {
        long s = Math.max(0, Duration.between(from, to).getSeconds());
        return (int) ((s + 59) / 60);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
