package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.finance.FinanceCalculator;
import com.bt.fretchain.primary.finance.FinanceCalculator.CouponCost;
import com.bt.fretchain.primary.finance.FinanceCalculator.DeliverySplit;
import com.bt.fretchain.primary.finance.FinanceCalculator.ItemSplit;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.*;
import com.bt.fretchain.primary.repository.OrderFinancialRepository;
import com.bt.fretchain.primary.repository.VendorMasterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static com.bt.fretchain.primary.finance.FinanceCalculator.xaf;

/**
 * Money of shop and restaurant orders:
 *  1. price: delivery fee by vehicle category and distance, VAT, coupon (see {@link #deliveryFee}, {@link #vat});
 *  2. snapshot at placement: the amounts and the percentages in force are frozen on the order ({@link #snapshot});
 *  3. settlement at delivery: the shares are booked into the wallets of the store, the delivery provider, Fretchain and
 *     the tax account ({@link #settle}). An order is settled exactly once.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreFinanceService {

    private final FinanceSettingService settings;
    private final OrderFinancialRepository financials;
    private final WalletService wallets;
    private final DispatchService dispatch;
    private final VendorMasterRepository vendorRepository;
    private final FleetDriverLedgerService fleetLedger;

    // ---------------------------------------------------------------- pricing

    /**
     * Delivery fee of a shop / restaurant order. With a pricing category configured (Finance settings) it is the category's
     * fare for the distance; otherwise, or when the distance is unknown, the store's own flat fee.
     */
    @Transactional(readOnly = true)
    public BigDecimal deliveryFee(Double distanceKm, BigDecimal storeFlatFee) {
        VehicleCategory c = settings.current().getStoreDeliveryCategory();
        if (c == null || distanceKm == null) {
            return storeFlatFee == null ? BigDecimal.ZERO : xaf(storeFlatFee);
        }
        return FinanceCalculator.deliveryFee(c.getBaseCharges(), c.getBaseFare(), c.getBaseKm(), c.getPerKmFare(), distanceKm);
    }

    @Transactional(readOnly = true)
    public BigDecimal vatPercent() {
        return settings.vatPercent();
    }

    @Transactional(readOnly = true)
    public boolean vatOnItems() {
        return Boolean.TRUE.equals(settings.current().getVatOnItems());
    }

    @Transactional(readOnly = true)
    public BigDecimal vat(BigDecimal itemTotal, BigDecimal deliveryFee) {
        return FinanceCalculator.vat(itemTotal, deliveryFee, settings.vatPercent(), Boolean.TRUE.equals(settings.current().getVatOnItems()));
    }

    // ---------------------------------------------------------------- snapshot at placement

    /** Freezes the order's money and the rules in force. Called once, right after the order is saved. */
    @Transactional
    public OrderFinancial snapshot(StoreOrder o, Coupon coupon) {
        OrderFinancial existing = financials.findByOrderTypeAndOrderUuid("STORE", o.getUuid()).orElse(null);
        if (existing != null) return existing;
        FinanceSetting s = settings.current();
        OrderFinancial f = new OrderFinancial();
        f.setOrderType("STORE");
        f.setOrderUuid(o.getUuid());
        f.setOrderNumber(o.getOrderNumber());
        f.setStoreType(o.getStoreType().name());
        f.setItemTotal(nz(o.getSubtotal()));
        f.setDeliveryFee(nz(o.getDeliveryFee()));
        f.setVatPercent(settings.vatPercent());
        f.setVatAmount(nz(o.getVatAmount()));
        f.setCouponDiscount(nz(o.getDiscountAmount()));
        f.setGrandTotal(nz(o.getTotalAmount()));

        // who bears the coupon
        CouponFunding by = null;
        BigDecimal share = null;
        if (coupon != null && f.getCouponDiscount().signum() > 0) {
            by = coupon.ownedByStore() ? CouponFunding.STORE : coupon.getFundedBy() != null ? coupon.getFundedBy() : s.getCouponFundedBy();
            share = coupon.getStoreSharePercent() != null ? coupon.getStoreSharePercent() : s.getCouponStoreSharePercent();
        }
        CouponCost cost = FinanceCalculator.couponCost(f.getCouponDiscount(), by, share);
        f.setCouponFundedBy(by);
        f.setCouponStoreBorne(cost.storeBorne());
        f.setCouponPlatformBorne(cost.platformBorne());

        // item commission: the store's own percentage when set, else the platform default for shops / restaurants
        BigDecimal own = o.getStoreType() == StoreType.SHOP
                ? (o.getShop() == null ? null : o.getShop().getCommissionPercentage())
                : (o.getRestaurant() == null ? null : o.getRestaurant().getCommissionPercentage());
        BigDecimal pct = own != null ? own
                : o.getStoreType() == StoreType.SHOP ? s.getShopCommissionPercent() : s.getRestaurantCommissionPercent();
        f.setItemCommissionPercent(pct);
        ItemSplit split = FinanceCalculator.itemSplit(f.getItemTotal(), cost.storeBorne(), pct);
        f.setItemCommission(split.commission());
        f.setStoreEarning(split.storeEarning());

        f.setIndependentCommissionPercent(s.getIndependentDriverCommissionPercent());
        f.setFleetCommissionPercent(s.getFleetOwnerCommissionPercent());
        f.setStoreDriverCommissionPercent(s.getStoreDriverCommissionPercent());
        f.setHoldHours(s.getSettlementHoldHours() == null ? 0 : s.getSettlementHoldHours());
        return financials.save(f);
    }

    // ---------------------------------------------------------------- settlement at delivery

    /**
     * Books the order's money. Safe to call again: a settled order is skipped, and every ledger row also carries an
     * idempotency key.
     */
    @Transactional
    public void settle(StoreOrder o) {
        OrderFinancial f = financials.findByOrderTypeAndOrderUuid("STORE", o.getUuid()).orElseGet(() -> snapshot(o, null));
        if (Boolean.TRUE.equals(f.getSettled())) return;
        String key = "settle:STORE:" + o.getUuid();
        WalletService.OrderRef ref = new WalletService.OrderRef("STORE", o.getUuid(), o.getOrderNumber());
        int hold = f.getHoldHours() == null ? 0 : f.getHoldHours();
        boolean shop = o.getStoreType() == StoreType.SHOP;

        // ---- who delivered, and the rate that applies
        Driver driver = o.getDriver();
        DeliveryProvider provider;
        BigDecimal pct;
        Wallet providerWallet;
        if (driver == null) {
            provider = DeliveryProvider.STORE_SELF;
            pct = nzp(f.getStoreDriverCommissionPercent());
            providerWallet = storeWallet(o);
        } else if (driver.getVendor() == null) {
            provider = DeliveryProvider.INDEPENDENT_DRIVER;
            pct = nzp(f.getIndependentCommissionPercent());
            providerWallet = wallets.wallet(WalletOwnerType.DRIVER, driver.getRecordId(), driver.getUuid(), driver.getFullName());
        } else {
            SystemUser v = driver.getVendor();
            boolean storeFleet = dispatch.dedicatedVendorIds().contains(v.getRecordId());
            provider = storeFleet ? DeliveryProvider.STORE_FLEET : DeliveryProvider.FLEET_OWNER;
            // a fleet owner's own agreed percentage (set when the vendor was added) wins over the platform default
            BigDecimal custom = vendorRepository.findByUser_RecordIdAndDeletedFalse(v.getRecordId()).map(VendorMaster::getCommissionPercentage).orElse(null);
            pct = storeFleet ? nzp(f.getStoreDriverCommissionPercent())
                    : custom != null ? custom : nzp(f.getFleetCommissionPercent());
            providerWallet = wallets.wallet(WalletOwnerType.VENDOR, v.getRecordId(), v.getUuid(), v.getFullName());
        }
        DeliverySplit delivery = FinanceCalculator.deliverySplit(f.getDeliveryFee(), pct);
        f.setDeliveryProvider(provider);
        f.setDeliveryCommissionPercent(pct);
        f.setDeliveryCommission(delivery.commission());
        f.setDeliveryEarning(delivery.earning());

        // ---- the store's earning
        Wallet store = storeWallet(o);
        wallets.earn(store, f.getStoreEarning(), WalletTxnType.EARNING, shop ? "ITEM_SALES_SHOP" : "ITEM_SALES_RESTAURANT", ref,
                "Item sales of " + o.getOrderNumber() + " (commission " + f.getItemCommissionPercent().stripTrailingZeros().toPlainString() + "%)",
                key + ":store", hold);
        // ---- the delivery provider's earning
        wallets.earn(providerWallet, f.getDeliveryEarning(), WalletTxnType.EARNING, "DELIVERY_" + provider.name(), ref,
                "Delivery of " + o.getOrderNumber() + " (Fretchain commission " + pct.stripTrailingZeros().toPlainString() + "%)",
                key + ":delivery", hold);

        // ---- Fretchain: commissions are recorded separately, then the coupon cost it bears
        Wallet platform = wallets.platform();
        wallets.earn(platform, f.getItemCommission(), WalletTxnType.COMMISSION, shop ? "ITEM_COMMISSION_SHOP" : "ITEM_COMMISSION_RESTAURANT",
                ref, "Item commission " + o.getOrderNumber(), key + ":item-commission", 0);
        wallets.earn(platform, f.getDeliveryCommission(), WalletTxnType.COMMISSION, "DELIVERY_COMMISSION_" + provider.name(),
                ref, "Delivery commission " + o.getOrderNumber(), key + ":delivery-commission", 0);
        if (f.getCouponPlatformBorne().signum() > 0) {
            wallets.post(platform, WalletTxnType.COUPON_COST, false, WalletBalanceType.AVAILABLE, f.getCouponPlatformBorne(), "COUPON_COST",
                    ref, "Coupon paid by Fretchain " + o.getOrderNumber(), key + ":coupon", null, null, "System", true);
        }
        // ---- VAT collected, held for the tax authority
        wallets.earn(wallets.tax(), f.getVatAmount(), WalletTxnType.VAT, "VAT", ref, "VAT " + o.getOrderNumber(), key + ":vat", 0);

        // ---- cash on delivery: the party that took the cash owes it (net balance = earnings - cash collected).
        // The part the customer paid from the wallet was never in cash: Fretchain already holds it.
        BigDecimal cash = f.getGrandTotal().subtract(o.getWalletPaid() == null ? BigDecimal.ZERO : o.getWalletPaid());
        f.setCashCollected(cash.max(BigDecimal.ZERO));
        if (cash.signum() > 0 && o.getPaymentMethod() != StorePaymentMethod.WALLET) {
            wallets.post(providerWallet, WalletTxnType.COD_COLLECTED, false, WalletBalanceType.AVAILABLE, cash, "COD",
                    ref, "Cash collected on delivery " + o.getOrderNumber(), key + ":cod", null, null, "System", true);
        }

        f.setSettled(true);
        f.setSettledAt(LocalDateTime.now());
        financials.save(f);
        if (driver != null && driver.getVendor() != null) {
            fleetLedger.onTripSettled(driver, "STORE", o.getUuid(), o.getOrderNumber(), f.getDeliveryEarning(),
                    o.getPaymentMethod() != StorePaymentMethod.WALLET ? cash : BigDecimal.ZERO);
        }
        log.info("Settled store order {}: store {} + delivery {} ({}), commissions {} + {}, VAT {}", o.getOrderNumber(),
                f.getStoreEarning(), f.getDeliveryEarning(), provider, f.getItemCommission(), f.getDeliveryCommission(), f.getVatAmount());
    }

    private Wallet storeWallet(StoreOrder o) {
        if (o.getStoreType() == StoreType.SHOP) {
            ShopMaster s = o.getShop();
            return wallets.wallet(WalletOwnerType.SHOP, s.getRecordId(), s.getUuid(), s.getNameEn());
        }
        RestaurantMaster r = o.getRestaurant();
        return wallets.wallet(WalletOwnerType.RESTAURANT, r.getRecordId(), r.getUuid(), r.getNameEn());
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal nzp(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
