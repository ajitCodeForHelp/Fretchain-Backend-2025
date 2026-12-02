package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.messaging.OrangeMoneyClient;
import com.bt.fretchain.messaging.OrangeMoneyClient.OrangeMoneyException;
import com.bt.fretchain.messaging.OrangeMoneyClient.PaymentState;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.PaymentTransaction;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.PaymentStatus;
import com.bt.fretchain.primary.pojo.enums.UserTypeEnum;
import com.bt.fretchain.primary.pojo.enums.WalletBalanceType;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.pojo.enums.WalletTxnType;
import com.bt.fretchain.primary.repository.PaymentTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Customer wallet top-ups through Orange Money.
 * Rules that keep the money safe:
 *  - a wallet is credited ONLY after Orange's own status call says SUCCESSFULL (a callback is just a hint to check),
 *  - at most once per payment (idempotency key + a per-payment lock),
 *  - one open top-up at a time per customer, and a limit per hour,
 *  - a payment that Orange later confirms is credited even if we had already shown it as expired.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final Pattern MSISDN = Pattern.compile("^6\\d{8}$");
    private static final Set<PaymentStatus> OPEN = EnumSet.of(PaymentStatus.CREATED, PaymentStatus.PENDING);
    private static final String ID_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    /** The customer has 15 minutes at Orange; we wait a little longer before showing "expired". */
    private static final int EXPIRY_MINUTES = 20;
    private static final int MAX_ATTEMPTS_PER_HOUR = 10;

    private final PaymentTransactionRepository payments;
    private final OrangeMoneyClient orange;
    private final WalletService wallets;
    private final PlatformTransactionManager txManager;

    @Value("${payment.topup.min:500}") private long minTopup;
    @Value("${payment.topup.max:1000000}") private long maxTopup;

    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public FinanceDTO.WalletConfig config() {
        FinanceDTO.WalletConfig c = new FinanceDTO.WalletConfig();
        c.setTopupAvailable(orange.isConfigured());
        c.setMinTopup(BigDecimal.valueOf(minTopup));
        c.setMaxTopup(BigDecimal.valueOf(maxTopup));
        return c;
    }

    // ---------------------------------------------------------------- start a top-up

    /** Sends the Orange Money prompt to the customer's phone. Not transactional: the record is saved before Orange is called. */
    public FinanceDTO.PaymentView startTopup(SystemUser customer, FinanceDTO.TopupRequest req) {
        requireCustomer(customer);
        if (!orange.isConfigured()) {
            throw new BadRequestException("payment.unavailable");
        }
        if (req.getAmount() == null || req.getAmount().compareTo(BigDecimal.valueOf(minTopup)) < 0
                || req.getAmount().compareTo(BigDecimal.valueOf(maxTopup)) > 0 || req.getAmount().stripTrailingZeros().scale() > 0) {
            throw new BadRequestException("payment.amount.invalid");
        }
        String msisdn = normalizeMsisdn(req.getMsisdn());
        if (msisdn == null) {
            throw new BadRequestException("payment.msisdn.invalid");
        }
        if (payments.countByCustomer_RecordIdAndStatusIn(customer.getRecordId(), OPEN) > 0) {
            // an unanswered prompt may be stale: check it once before refusing
            for (PaymentTransaction open : payments.findTop20ByCustomer_RecordIdOrderByCreatedAtDesc(customer.getRecordId())) {
                if (OPEN.contains(open.getStatus())) reconcile(open);
            }
            if (payments.countByCustomer_RecordIdAndStatusIn(customer.getRecordId(), OPEN) > 0) {
                throw new BadRequestException("payment.pending.exists");
            }
        }
        if (payments.countByCustomer_RecordIdAndCreatedAtAfter(customer.getRecordId(), LocalDateTime.now().minusHours(1)) >= MAX_ATTEMPTS_PER_HOUR) {
            throw new BadRequestException("payment.toomany");
        }

        PaymentTransaction t = new PaymentTransaction();
        t.setReference(newReference());
        t.setCustomer(customer);
        t.setMsisdn(msisdn);
        t.setAmount(req.getAmount());
        t.setExpiresAt(LocalDateTime.now().plusMinutes(EXPIRY_MINUTES));
        t.setCreatedBy(customer.getRecordId());
        t = payments.save(t);
        try {
            String payToken = orange.requestPayment(t.getReference(), msisdn, req.getAmount().longValue(), "Fretchain wallet top-up " + t.getReference());
            t.setPayToken(payToken);
            t.setStatus(PaymentStatus.PENDING);
            t.setProviderStatus("PENDING");
            payments.save(t);
        } catch (OrangeMoneyException e) {
            log.warn("Top-up {} could not be started: {}", t.getReference(), e.getMessage());
            t.setStatus(PaymentStatus.FAILED);
            t.setMessage("Orange Money could not send the request. Please try again.");
            t.setCompletedAt(LocalDateTime.now());
            payments.save(t);
            throw new BadRequestException("payment.failed");
        }
        return view(t);
    }

    // ---------------------------------------------------------------- follow it

    /** The customer's screen polls this. It asks Orange while the payment is still open. */
    public FinanceDTO.PaymentView statusOf(String reference, SystemUser customer) {
        requireCustomer(customer);
        PaymentTransaction t = payments.findByReference(reference)
                .filter(x -> x.getCustomer().getRecordId().equals(customer.getRecordId()))
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        return view(reconcile(t));
    }

    public List<FinanceDTO.PaymentView> recent(SystemUser customer) {
        requireCustomer(customer);
        return payments.findTop20ByCustomer_RecordIdOrderByCreatedAtDesc(customer.getRecordId()).stream().map(this::view).toList();
    }

    /**
     * Brings one payment up to date with Orange and credits the wallet when (and only when) Orange confirms it.
     * Also used for payments we showed as expired: if Orange confirms them later the customer still gets the money.
     */
    public PaymentTransaction reconcile(PaymentTransaction t) {
        if (t.getPayToken() == null || Boolean.TRUE.equals(t.getCredited()) || !orange.isConfigured()) {
            return t;
        }
        if (t.getStatus() == PaymentStatus.FAILED || t.getStatus() == PaymentStatus.CANCELLED) {
            return t;      // final: Orange said so
        }
        synchronized (locks.computeIfAbsent(t.getReference(), k -> new Object())) {
            PaymentTransaction fresh = payments.findById(t.getRecordId()).orElse(t);
            if (Boolean.TRUE.equals(fresh.getCredited())) return fresh;
            PaymentState st;
            try {
                st = orange.status(fresh.getPayToken());
            } catch (OrangeMoneyException e) {
                log.warn("Could not check payment {}: {}", fresh.getReference(), e.getMessage());
                return fresh;                       // try again at the next poll
            }
            fresh.setProviderStatus(st.status());
            if (st.successful()) {
                credit(fresh);
            } else if ("FAILED".equals(st.status())) {
                close(fresh, PaymentStatus.FAILED, st.message() != null ? st.message() : "The payment failed.");
            } else if ("CANCELLED".equals(st.status())) {
                close(fresh, PaymentStatus.CANCELLED, "You cancelled the payment.");
            } else if ("EXPIRED".equals(st.status()) || (fresh.getExpiresAt() != null && LocalDateTime.now().isAfter(fresh.getExpiresAt()) && OPEN.contains(fresh.getStatus()))) {
                close(fresh, PaymentStatus.EXPIRED, "The payment request expired. Please try again.");
            } else if (OPEN.contains(fresh.getStatus())) {
                fresh.setStatus(PaymentStatus.PENDING);
                payments.save(fresh);
            }
            return fresh;
        }
    }

    private void close(PaymentTransaction t, PaymentStatus status, String message) {
        t.setStatus(status);
        t.setMessage(message);
        t.setCompletedAt(LocalDateTime.now());
        payments.save(t);
    }

    private void credit(PaymentTransaction t) {
        // everything is loaded inside the transaction: this also runs from the background job, where no web request keeps a session open
        new TransactionTemplate(txManager).executeWithoutResult(s -> {
            PaymentTransaction p = payments.findById(t.getRecordId()).orElseThrow();
            SystemUser c = p.getCustomer();
            Wallet w = wallets.wallet(WalletOwnerType.CUSTOMER, c.getRecordId(), c.getUuid(), c.getFullName());
            wallets.post(w, WalletTxnType.TOPUP, true, WalletBalanceType.AVAILABLE, p.getAmount(), "TOPUP", WalletService.OrderRef.NONE,
                    "Top-up by Orange Money " + p.getReference(), "topup:" + p.getReference(), null, null, "Orange Money", false);
            p.setStatus(PaymentStatus.SUCCESSFUL);
            p.setCredited(true);
            p.setMessage(null);
            p.setCompletedAt(LocalDateTime.now());
            payments.save(p);
        });
        t.setStatus(PaymentStatus.SUCCESSFUL);
        t.setCredited(true);
        t.setMessage(null);
        t.setCompletedAt(LocalDateTime.now());
        log.info("Top-up {} credited: {}", t.getReference(), t.getAmount());
    }

    // ---------------------------------------------------------------- admin

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public com.bt.fretchain.bean.DataTableResponsePacket<FinanceDTO.AdminPaymentView> adminList(FinanceDTO.PaymentListRequest req) {
        org.springframework.data.jpa.domain.Specification<PaymentTransaction> spec = (root, q, cb) -> {
            List<jakarta.persistence.criteria.Predicate> p = new java.util.ArrayList<>();
            if (req.getStatus() != null) p.add(cb.equal(root.get("status"), req.getStatus()));
            if (req.getSearch() != null && !req.getSearch().isBlank()) {
                String like = "%" + req.getSearch().trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("reference")), like), cb.like(root.get("msisdn"), like),
                        cb.like(cb.lower(root.get("customer").get("fullName")), like)));
            }
            return cb.and(p.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return com.bt.fretchain.utils.PaginationUtils.createResponse(payments.findAll(spec,
                org.springframework.data.domain.PageRequest.of(req.getPageNumber(), req.getPageSize(),
                        org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt", "recordId")))
                .map(t -> {
                    FinanceDTO.AdminPaymentView v = new FinanceDTO.AdminPaymentView();
                    v.setReference(t.getReference());
                    v.setProvider(t.getProvider());
                    v.setCustomerName(t.getCustomer().getFullName());
                    v.setCustomerMobile(t.getCustomer().getMobile());
                    v.setMsisdn(t.getMsisdn());
                    v.setAmount(t.getAmount());
                    v.setStatus(t.getStatus());
                    v.setProviderStatus(t.getProviderStatus());
                    v.setPayToken(t.getPayToken());
                    v.setMessage(t.getMessage());
                    v.setCredited(Boolean.TRUE.equals(t.getCredited()));
                    v.setCreatedAt(t.getCreatedAt());
                    v.setCompletedAt(t.getCompletedAt());
                    return v;
                }));
    }

    /** Admin: ask Orange again about one payment (for a customer who says they paid). Credits at most once, as always. */
    public FinanceDTO.AdminPaymentView adminRecheck(String reference) {
        PaymentTransaction t = payments.findByReference(reference).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        reconcile(t);
        FinanceDTO.PaymentListRequest r = new FinanceDTO.PaymentListRequest();
        r.setSearch(reference);
        return adminList(r).getData().get(0);
    }

    // ---------------------------------------------------------------- background + callback

    /** Checks every open payment (and recently expired ones, in case the customer paid late). */
    @Scheduled(fixedDelay = 30_000, initialDelay = 45_000)
    public void reconcileOpen() {
        if (!orange.isConfigured()) return;
        List<PaymentTransaction> list = payments.findTop50ByStatusInAndCreatedAtAfterOrderByCreatedAtAsc(
                EnumSet.of(PaymentStatus.CREATED, PaymentStatus.PENDING, PaymentStatus.EXPIRED), LocalDateTime.now().minusHours(6));
        for (PaymentTransaction t : list) {
            try {
                reconcile(t);
            } catch (Exception e) {
                log.warn("Reconcile of {} failed: {}", t.getReference(), e.getMessage());
            }
        }
    }

    /**
     * Orange's notification. It is NOT trusted (it is not signed): it only tells us which payment to look at, and the answer
     * comes from Orange's status API. Unknown tokens are ignored.
     */
    public void onNotification(String payToken) {
        if (payToken == null || payToken.isBlank() || payToken.length() > 60) return;
        payments.findByPayToken(payToken.trim()).ifPresent(this::reconcile);
    }

    // ---------------------------------------------------------------- helpers

    private FinanceDTO.PaymentView view(PaymentTransaction t) {
        FinanceDTO.PaymentView v = new FinanceDTO.PaymentView();
        v.setReference(t.getReference());
        v.setStatus(t.getStatus());
        v.setAmount(t.getAmount());
        String m = t.getMsisdn();
        v.setMsisdn(m == null || m.length() < 6 ? m : m.substring(0, 2) + "****" + m.substring(m.length() - 3));
        v.setMessage(t.getMessage());
        v.setCreatedAt(t.getCreatedAt());
        v.setCompletedAt(t.getCompletedAt());
        v.setExpiresAt(t.getExpiresAt());
        v.setWaiting(OPEN.contains(t.getStatus()));
        return v;
    }

    static String normalizeMsisdn(String raw) {
        if (raw == null) return null;
        String d = raw.replaceAll("[^0-9]", "");
        if (d.length() == 12 && d.startsWith("237")) d = d.substring(3);
        return MSISDN.matcher(d).matches() ? d : null;
    }

    private static void requireCustomer(SystemUser u) {
        if (u == null || u.getUserType() != UserTypeEnum.CUSTOMER) {
            throw new com.bt.fretchain.exception.ForbiddenException("access.denied");
        }
    }

    private String newReference() {
        for (int i = 0; i < 10; i++) {
            StringBuilder sb = new StringBuilder("TOP").append(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)).append('-');
            for (int k = 0; k < 8; k++) sb.append(ID_CHARS.charAt(RANDOM.nextInt(ID_CHARS.length())));
            if (!payments.existsByReference(sb.toString())) return sb.toString();
        }
        throw new IllegalStateException("could not generate a payment reference");
    }
}
