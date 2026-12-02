package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.WalletTransaction;
import com.bt.fretchain.primary.pojo.enums.WalletBalanceType;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.pojo.enums.WalletTxnType;
import com.bt.fretchain.primary.repository.WalletRepository;
import com.bt.fretchain.primary.repository.WalletTransactionRepository;
import com.bt.fretchain.utils.PaginationUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The ledger. Every change of a balance is one WalletTransaction with its own transaction id; balances are never edited
 * directly. A wallet row is locked while it changes, and a business event carries an idempotency key so it can never be
 * booked twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WalletService {

    private static final String ID_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // no 0/O/1/I
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WalletRepository wallets;
    private final WalletTransactionRepository txns;

    /** The order a movement belongs to (all null for a top-up or a withdrawal). */
    public record OrderRef(String type, String uuid, String number) {
        public static final OrderRef NONE = new OrderRef(null, null, null);
    }

    // ---------------------------------------------------------------- wallets

    /** The owner's wallet, created on first use. */
    @Transactional
    public Wallet wallet(WalletOwnerType type, Long ownerId, String ownerUuid, String ownerName) {
        Wallet w = wallets.findByOwnerTypeAndOwnerId(type, ownerId).orElse(null);
        if (w == null) {
            w = new Wallet();
            w.setOwnerType(type);
            w.setOwnerId(ownerId);
            w.setOwnerUuid(ownerUuid);
            w.setOwnerName(ownerName);
            w = wallets.saveAndFlush(w);
        } else if (ownerName != null && !ownerName.equals(w.getOwnerName())) {
            w.setOwnerName(ownerName);   // keep the display name current
            w = wallets.save(w);
        }
        return w;
    }

    @Transactional
    public Wallet platform() {
        return wallet(WalletOwnerType.PLATFORM, 0L, null, "Fretchain");
    }

    @Transactional
    public Wallet tax() {
        return wallet(WalletOwnerType.PLATFORM_TAX, 0L, null, "VAT collected");
    }

    /** The available balance of an owner, or zero when no wallet exists yet. Read-only: it never creates a wallet. */
    @Transactional(readOnly = true)
    public BigDecimal availableOf(WalletOwnerType type, Long ownerId) {
        return wallets.findByOwnerTypeAndOwnerId(type, ownerId).map(Wallet::getAvailableBalance).orElse(BigDecimal.ZERO);
    }

    @Transactional(readOnly = true)
    public Wallet byUuid(String uuid) {
        return wallets.findByUuid(uuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
    }

    // ---------------------------------------------------------------- posting

    /**
     * Books one movement. Returns null when the idempotency key was already used (the event is already in the ledger).
     * allowNegative: only for cash a driver owes and for admin adjustments; everything else must be covered by the balance.
     */
    @Transactional
    public WalletTransaction post(Wallet wallet, WalletTxnType type, boolean credit, WalletBalanceType balance, BigDecimal amount,
                                  String category, OrderRef order, String description, String idempotencyKey,
                                  LocalDateTime releaseAt, Long withdrawalId, String actor, boolean allowNegative) {
        if (amount == null || amount.signum() <= 0) {
            throw new BadRequestException("finance.amount.invalid");
        }
        if (idempotencyKey != null && txns.existsByIdempotencyKey(idempotencyKey)) {
            return null;
        }
        Wallet w = wallets.lockById(wallet.getRecordId()).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        BigDecimal delta = credit ? amount : amount.negate();
        switch (balance) {
            case AVAILABLE -> w.setAvailableBalance(w.getAvailableBalance().add(delta));
            case PENDING -> w.setPendingBalance(w.getPendingBalance().add(delta));
            case WITHDRAWN -> w.setWithdrawnBalance(w.getWithdrawnBalance().add(delta));
        }
        // only money going OUT must be covered: a credit may land on a wallet that is negative (cash the driver still owes)
        if (!credit && !allowNegative && (w.getAvailableBalance().signum() < 0 || w.getPendingBalance().signum() < 0)) {
            throw new BadRequestException("wallet.insufficient");
        }
        wallets.save(w);

        WalletTransaction t = new WalletTransaction();
        t.setTxnId(newTxnId());
        t.setWallet(w);
        t.setType(type);
        t.setCredit(credit);
        t.setBalanceType(balance);
        t.setAmount(amount);
        t.setAvailableAfter(w.getAvailableBalance());
        t.setPendingAfter(w.getPendingBalance());
        t.setCategory(category);
        if (order != null) {
            t.setOrderType(order.type());
            t.setOrderUuid(order.uuid());
            t.setOrderNumber(order.number());
        }
        t.setDescription(description);
        t.setIdempotencyKey(idempotencyKey);
        t.setReleaseAt(releaseAt);
        t.setReleased(balance == WalletBalanceType.PENDING && credit ? Boolean.FALSE : null);
        t.setWithdrawalId(withdrawalId);
        t.setActor(actor);
        return txns.save(t);
    }

    /** Money in. releaseHours > 0 keeps it Pending until then. */
    @Transactional
    public WalletTransaction earn(Wallet wallet, BigDecimal amount, WalletTxnType type, String category, OrderRef order,
                                  String description, String idempotencyKey, int releaseHours) {
        if (amount == null || amount.signum() <= 0) return null;
        if (releaseHours > 0) {
            return post(wallet, type, true, WalletBalanceType.PENDING, amount, category, order, description, idempotencyKey,
                    LocalDateTime.now().plusHours(releaseHours), null, "System", false);
        }
        return post(wallet, type, true, WalletBalanceType.AVAILABLE, amount, category, order, description, idempotencyKey, null, null, "System", false);
    }

    private String newTxnId() {
        for (int i = 0; i < 10; i++) {
            StringBuilder sb = new StringBuilder("TX").append(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)).append('-');
            for (int k = 0; k < 8; k++) sb.append(ID_CHARS.charAt(RANDOM.nextInt(ID_CHARS.length())));
            String id = sb.toString();
            if (!txns.existsByTxnId(id)) return id;
        }
        throw new IllegalStateException("could not generate a transaction id");
    }

    // ---------------------------------------------------------------- pending -> available

    /** Earnings whose waiting time is over become available. Runs every minute and before a balance is read. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    @Transactional
    public int releaseDue() {
        int n = 0;
        List<WalletTransaction> due = txns.findByCreditTrueAndBalanceTypeAndReleasedFalseAndReleaseAtBefore(WalletBalanceType.PENDING, LocalDateTime.now());
        for (WalletTransaction t : due) {
            Wallet w = wallets.lockById(t.getWallet().getRecordId()).orElse(null);
            if (w == null || Boolean.TRUE.equals(t.getReleased())) continue;
            w.setPendingBalance(w.getPendingBalance().subtract(t.getAmount()));
            w.setAvailableBalance(w.getAvailableBalance().add(t.getAmount()));
            wallets.save(w);
            t.setReleased(true);
            txns.save(t);
            WalletTransaction r = new WalletTransaction();
            r.setTxnId(newTxnId());
            r.setWallet(w);
            r.setType(WalletTxnType.RELEASE);
            r.setCredit(true);
            r.setBalanceType(WalletBalanceType.AVAILABLE);
            r.setAmount(t.getAmount());
            r.setAvailableAfter(w.getAvailableBalance());
            r.setPendingAfter(w.getPendingBalance());
            r.setCategory(t.getCategory());
            r.setOrderType(t.getOrderType());
            r.setOrderUuid(t.getOrderUuid());
            r.setOrderNumber(t.getOrderNumber());
            r.setDescription("Released from pending (" + t.getTxnId() + ")");
            r.setActor("System");
            txns.save(r);
            n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- reading

    @Transactional
    public FinanceDTO.WalletView view(Wallet w) {
        releaseDue();
        Wallet fresh = wallets.findById(w.getRecordId()).orElse(w);
        FinanceDTO.WalletView v = new FinanceDTO.WalletView();
        v.setUuid(fresh.getUuid());
        v.setOwnerType(fresh.getOwnerType());
        v.setOwnerUuid(fresh.getOwnerUuid());
        v.setOwnerName(fresh.getOwnerName());
        v.setAvailableBalance(fresh.getAvailableBalance());
        v.setPendingBalance(fresh.getPendingBalance());
        v.setWithdrawnBalance(fresh.getWithdrawnBalance());
        v.setCreatedAt(fresh.getCreatedAt());
        return v;
    }

    @Transactional(readOnly = true)
    public DataTableResponsePacket<FinanceDTO.WalletView> list(FinanceDTO.WalletListRequest req) {
        Specification<Wallet> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (req.getOwnerType() != null) p.add(cb.equal(root.get("ownerType"), req.getOwnerType()));
            if (req.getSearch() != null && !req.getSearch().isBlank()) {
                p.add(cb.like(cb.lower(root.get("ownerName")), "%" + req.getSearch().trim().toLowerCase() + "%"));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return PaginationUtils.createResponse(wallets.findAll(spec,
                PageRequest.of(req.getPageNumber(), req.getPageSize(), Sort.by(Sort.Direction.DESC, "availableBalance")))
                .map(w -> {
                    FinanceDTO.WalletView v = new FinanceDTO.WalletView();
                    v.setUuid(w.getUuid());
                    v.setOwnerType(w.getOwnerType());
                    v.setOwnerUuid(w.getOwnerUuid());
                    v.setOwnerName(w.getOwnerName());
                    v.setAvailableBalance(w.getAvailableBalance());
                    v.setPendingBalance(w.getPendingBalance());
                    v.setWithdrawnBalance(w.getWithdrawnBalance());
                    v.setCreatedAt(w.getCreatedAt());
                    return v;
                }));
    }

    @Transactional(readOnly = true)
    public DataTableResponsePacket<FinanceDTO.TxnView> transactions(Wallet wallet, FinanceDTO.TxnListRequest req) {
        Specification<WalletTransaction> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("wallet").get("recordId"), wallet.getRecordId()));
            if (req.getType() != null) p.add(cb.equal(root.get("type"), req.getType()));
            if (req.getCategory() != null && !req.getCategory().isBlank()) p.add(cb.equal(root.get("category"), req.getCategory()));
            if (req.getOrderNumber() != null && !req.getOrderNumber().isBlank()) p.add(cb.equal(root.get("orderNumber"), req.getOrderNumber().trim()));
            return cb.and(p.toArray(new Predicate[0]));
        };
        return PaginationUtils.createResponse(txns.findAll(spec,
                PageRequest.of(req.getPageNumber(), req.getPageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "recordId")))
                .map(WalletService::toView));
    }

    public static FinanceDTO.TxnView toView(WalletTransaction t) {
        FinanceDTO.TxnView v = new FinanceDTO.TxnView();
        v.setTxnId(t.getTxnId());
        v.setType(t.getType());
        v.setCredit(t.isCredit());
        v.setBalanceType(t.getBalanceType());
        v.setAmount(t.getAmount());
        v.setAvailableAfter(t.getAvailableAfter());
        v.setPendingAfter(t.getPendingAfter());
        v.setCategory(t.getCategory());
        v.setOrderType(t.getOrderType());
        v.setOrderUuid(t.getOrderUuid());
        v.setOrderNumber(t.getOrderNumber());
        v.setDescription(t.getDescription());
        v.setReleaseAt(t.getReleaseAt());
        v.setReleased(t.getReleased());
        v.setActor(t.getActor());
        v.setCreatedAt(t.getCreatedAt());
        return v;
    }
}
