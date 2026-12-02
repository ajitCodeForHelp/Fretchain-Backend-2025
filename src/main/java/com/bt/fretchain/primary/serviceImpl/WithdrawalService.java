package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.WithdrawalRequest;
import com.bt.fretchain.primary.pojo.enums.WalletBalanceType;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.pojo.enums.WalletTxnType;
import com.bt.fretchain.primary.pojo.enums.WithdrawalStatus;
import com.bt.fretchain.primary.repository.WithdrawalRequestRepository;
import com.bt.fretchain.utils.PaginationUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Manual withdrawals. The owner asks: the money leaves the Available balance at once (so it cannot be spent twice).
 * The admin approves or rejects (a rejection returns the money), pays outside the system by mobile money or bank
 * transfer, and records the payment reference: only then does it count as Withdrawn.
 */
@Service
@RequiredArgsConstructor
public class WithdrawalService {

    private static final Set<WalletOwnerType> CAN_WITHDRAW = EnumSet.of(WalletOwnerType.DRIVER, WalletOwnerType.VENDOR, WalletOwnerType.SHOP, WalletOwnerType.RESTAURANT);
    private static final String ID_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WithdrawalRequestRepository repository;
    private final WalletService walletService;
    private final FinanceSettingService settings;

    // ---------------------------------------------------------------- the owner

    @Transactional
    public FinanceDTO.WithdrawalView request(Wallet wallet, FinanceDTO.WithdrawalCreate r, String actorName) {
        if (!CAN_WITHDRAW.contains(wallet.getOwnerType())) {
            throw new BadRequestException("withdrawal.notallowed");
        }
        if (r.getAmount() == null || r.getAmount().signum() <= 0) {
            throw new BadRequestException("finance.amount.invalid");
        }
        if (r.getMethod() == null || blank(r.getAccountNumber()) || blank(r.getAccountName())) {
            throw new BadRequestException("withdrawal.account.required");
        }
        BigDecimal min = settings.current().getMinWithdrawalAmount();
        if (min != null && r.getAmount().compareTo(min) < 0) {
            throw new BadRequestException("withdrawal.min");
        }
        walletService.releaseDue();
        WithdrawalRequest w = new WithdrawalRequest();
        w.setRequestNumber(newNumber());
        w.setWallet(wallet);
        w.setAmount(FinanceCalc.xaf(r.getAmount()));
        w.setMethod(r.getMethod());
        w.setProvider(trim(r.getProvider(), 60));
        w.setAccountName(trim(r.getAccountName(), 150));
        w.setAccountNumber(trim(r.getAccountNumber(), 80));
        w.setRequestedNote(trim(r.getNote(), 300));
        w = repository.save(w);
        // the money is held now (fails when the available balance does not cover it)
        walletService.post(wallet, WalletTxnType.WITHDRAWAL_REQUEST, false, WalletBalanceType.AVAILABLE, w.getAmount(), "WITHDRAWAL",
                WalletService.OrderRef.NONE, "Withdrawal request " + w.getRequestNumber(), "wd:" + w.getRecordId() + ":request", null,
                w.getRecordId(), actorName, false);
        return view(w);
    }

    @Transactional(readOnly = true)
    public DataTableResponsePacket<FinanceDTO.WithdrawalView> listForWallet(Wallet wallet, FinanceDTO.WithdrawalListRequest req) {
        Specification<WithdrawalRequest> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("wallet").get("recordId"), wallet.getRecordId()));
            if (req.getStatus() != null) p.add(cb.equal(root.get("status"), req.getStatus()));
            return cb.and(p.toArray(new Predicate[0]));
        };
        return page(spec, req);
    }

    // ---------------------------------------------------------------- the admin

    @Transactional(readOnly = true)
    public DataTableResponsePacket<FinanceDTO.WithdrawalView> list(FinanceDTO.WithdrawalListRequest req) {
        Specification<WithdrawalRequest> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (req.getStatus() != null) p.add(cb.equal(root.get("status"), req.getStatus()));
            if (req.getOwnerType() != null) p.add(cb.equal(root.get("wallet").get("ownerType"), req.getOwnerType()));
            if (req.getSearch() != null && !req.getSearch().isBlank()) {
                String like = "%" + req.getSearch().trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("requestNumber")), like), cb.like(cb.lower(root.get("accountName")), like),
                        cb.like(cb.lower(root.get("wallet").get("ownerName")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return page(spec, req);
    }

    @Transactional(readOnly = true)
    public FinanceDTO.WithdrawalView get(String uuid) {
        return view(find(uuid));
    }

    @Transactional
    public FinanceDTO.WithdrawalView approve(String uuid, FinanceDTO.WithdrawalDecision d, SystemUser admin) {
        WithdrawalRequest w = find(uuid);
        require(w, WithdrawalStatus.REQUESTED);
        w.setStatus(WithdrawalStatus.APPROVED);
        w.setAdminNote(trim(d == null ? null : d.getNote(), 300));
        review(w, admin);
        return view(repository.save(w));
    }

    @Transactional
    public FinanceDTO.WithdrawalView reject(String uuid, FinanceDTO.WithdrawalDecision d, SystemUser admin) {
        WithdrawalRequest w = find(uuid);
        if (w.getStatus() != WithdrawalStatus.REQUESTED && w.getStatus() != WithdrawalStatus.APPROVED) {
            throw new BadRequestException("withdrawal.status.invalid");
        }
        if (d == null || blank(d.getNote())) {
            throw new BadRequestException("withdrawal.reason.required");
        }
        w.setStatus(WithdrawalStatus.REJECTED);
        w.setAdminNote(trim(d.getNote(), 300));
        review(w, admin);
        repository.save(w);
        // the held money goes back to the owner
        walletService.post(w.getWallet(), WalletTxnType.WITHDRAWAL_REJECTED, true, WalletBalanceType.AVAILABLE, w.getAmount(), "WITHDRAWAL",
                WalletService.OrderRef.NONE, "Withdrawal " + w.getRequestNumber() + " rejected", "wd:" + w.getRecordId() + ":reject", null,
                w.getRecordId(), admin.getFullName(), true);
        return view(w);
    }

    /** The admin has paid the owner (mobile money / bank) and records the reference. */
    @Transactional
    public FinanceDTO.WithdrawalView markPaid(String uuid, FinanceDTO.WithdrawalDecision d, SystemUser admin) {
        WithdrawalRequest w = find(uuid);
        require(w, WithdrawalStatus.APPROVED);
        if (d == null || blank(d.getPaymentReference())) {
            throw new BadRequestException("withdrawal.reference.required");
        }
        w.setStatus(WithdrawalStatus.PAID);
        w.setPaymentReference(trim(d.getPaymentReference(), 100));
        if (!blank(d.getNote())) w.setAdminNote(trim(d.getNote(), 300));
        w.setPaidAt(LocalDateTime.now());
        review(w, admin);
        repository.save(w);
        walletService.post(w.getWallet(), WalletTxnType.WITHDRAWAL_PAID, true, WalletBalanceType.WITHDRAWN, w.getAmount(), "WITHDRAWAL",
                WalletService.OrderRef.NONE, "Withdrawal " + w.getRequestNumber() + " paid (" + w.getPaymentReference() + ")",
                "wd:" + w.getRecordId() + ":paid", null, w.getRecordId(), admin.getFullName(), true);
        return view(w);
    }

    // ---------------------------------------------------------------- helpers

    private DataTableResponsePacket<FinanceDTO.WithdrawalView> page(Specification<WithdrawalRequest> spec, FinanceDTO.WithdrawalListRequest req) {
        return PaginationUtils.createResponse(repository.findAll(spec,
                PageRequest.of(req.getPageNumber(), req.getPageSize(), Sort.by(Sort.Direction.DESC, "createdAt", "recordId"))).map(this::view));
    }

    private WithdrawalRequest find(String uuid) {
        return repository.findByUuid(uuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
    }

    private static void require(WithdrawalRequest w, WithdrawalStatus expected) {
        if (w.getStatus() != expected) {
            throw new BadRequestException("withdrawal.status.invalid");
        }
    }

    private static void review(WithdrawalRequest w, SystemUser admin) {
        w.setReviewedBy(admin.getFullName());
        w.setReviewedAt(LocalDateTime.now());
        w.setModifiedBy(admin.getRecordId());
    }

    private String newNumber() {
        for (int i = 0; i < 10; i++) {
            StringBuilder sb = new StringBuilder("WD").append(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)).append('-');
            for (int k = 0; k < 6; k++) sb.append(ID_CHARS.charAt(RANDOM.nextInt(ID_CHARS.length())));
            if (!repository.existsByRequestNumber(sb.toString())) return sb.toString();
        }
        throw new IllegalStateException("could not generate a request number");
    }

    private FinanceDTO.WithdrawalView view(WithdrawalRequest w) {
        FinanceDTO.WithdrawalView v = new FinanceDTO.WithdrawalView();
        v.setUuid(w.getUuid());
        v.setRequestNumber(w.getRequestNumber());
        v.setOwnerType(w.getWallet().getOwnerType());
        v.setOwnerName(w.getWallet().getOwnerName());
        v.setWalletUuid(w.getWallet().getUuid());
        v.setAmount(w.getAmount());
        v.setMethod(w.getMethod());
        v.setProvider(w.getProvider());
        v.setAccountName(w.getAccountName());
        v.setAccountNumber(w.getAccountNumber());
        v.setStatus(w.getStatus());
        v.setRequestedNote(w.getRequestedNote());
        v.setAdminNote(w.getAdminNote());
        v.setPaymentReference(w.getPaymentReference());
        v.setReviewedBy(w.getReviewedBy());
        v.setReviewedAt(w.getReviewedAt());
        v.setPaidAt(w.getPaidAt());
        v.setCreatedAt(w.getCreatedAt());
        return v;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** Whole francs, same rule as the price calculations. */
    private static final class FinanceCalc {
        static BigDecimal xaf(BigDecimal v) {
            return com.bt.fretchain.primary.finance.FinanceCalculator.xaf(v);
        }
    }
}
