package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.messaging.OrangeMoneyClient;
import com.bt.fretchain.primary.pojo.PaymentMethodSetting;
import com.bt.fretchain.primary.pojo.enums.PaymentMethodType;
import com.bt.fretchain.primary.pojo.enums.PaymentOrderType;
import com.bt.fretchain.primary.repository.PaymentMethodSettingRepository;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Which payment methods customers see, per kind of order (admin: Settings > Payment methods).
 * Cash on delivery and the wallet are always ready; Orange Money is ready when its credentials are set on the server;
 * MTN MoMo is listed for the admin but not connected yet, so it is never offered.
 */
@Service
@RequiredArgsConstructor
public class PaymentMethodService implements ApplicationRunner {

    private final PaymentMethodSettingRepository repository;
    private final OrangeMoneyClient orange;

    @Getter
    @Setter
    public static class Row {
        private PaymentMethodType method;
        /** false when the gateway is not connected (it cannot be offered even if switched on) */
        private boolean gatewayReady;
        private Map<PaymentOrderType, Boolean> enabled = new EnumMap<>(PaymentOrderType.class);
    }

    @Getter
    @Setter
    public static class Update {
        private PaymentMethodType method;
        private PaymentOrderType orderType;
        private Boolean enabled;
    }

    @Getter
    @Setter
    public static class Option {
        private PaymentMethodType method;
    }

    /** Creates the missing rows: everything on, except MTN MoMo. */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (PaymentMethodType m : PaymentMethodType.values()) {
            for (PaymentOrderType t : PaymentOrderType.values()) {
                if (repository.findByMethodAndOrderType(m, t).isEmpty()) {
                    PaymentMethodSetting s = new PaymentMethodSetting();
                    s.setMethod(m);
                    s.setOrderType(t);
                    s.setEnabled(m != PaymentMethodType.MTN_MOMO);
                    repository.save(s);
                }
            }
        }
    }

    public boolean gatewayReady(PaymentMethodType m) {
        return switch (m) {
            case CASH_ON_DELIVERY, WALLET -> true;
            case ORANGE_MONEY -> orange.isConfigured();
            case MTN_MOMO -> false;
        };
    }

    @Transactional(readOnly = true)
    public boolean enabled(PaymentMethodType m, PaymentOrderType t) {
        return repository.findByMethodAndOrderType(m, t).map(s -> Boolean.TRUE.equals(s.getEnabled())).orElse(m != PaymentMethodType.MTN_MOMO);
    }

    /** What the customer can choose for this kind of order. */
    @Transactional(readOnly = true)
    public List<Option> offered(PaymentOrderType t) {
        List<Option> out = new ArrayList<>();
        for (PaymentMethodType m : PaymentMethodType.values()) {
            if (gatewayReady(m) && enabled(m, t)) {
                Option o = new Option();
                o.setMethod(m);
                out.add(o);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- admin

    @Transactional(readOnly = true)
    public List<Row> matrix() {
        List<Row> rows = new ArrayList<>();
        for (PaymentMethodType m : PaymentMethodType.values()) {
            Row r = new Row();
            r.setMethod(m);
            r.setGatewayReady(gatewayReady(m));
            for (PaymentOrderType t : PaymentOrderType.values()) {
                r.getEnabled().put(t, enabled(m, t));
            }
            rows.add(r);
        }
        return rows;
    }

    @Transactional
    public List<Row> update(List<Update> changes) {
        if (changes != null) {
            for (Update u : changes) {
                if (u.getMethod() == null || u.getOrderType() == null || u.getEnabled() == null) continue;
                PaymentMethodSetting s = repository.findByMethodAndOrderType(u.getMethod(), u.getOrderType()).orElseGet(() -> {
                    PaymentMethodSetting n = new PaymentMethodSetting();
                    n.setMethod(u.getMethod());
                    n.setOrderType(u.getOrderType());
                    return n;
                });
                s.setEnabled(u.getEnabled());
                repository.save(s);
            }
        }
        // an order must always be payable: at least one way must stay on for every kind of order
        for (PaymentOrderType t : PaymentOrderType.values()) {
            boolean any = false;
            for (PaymentMethodType m : PaymentMethodType.values()) {
                if (enabled(m, t) && (m == PaymentMethodType.CASH_ON_DELIVERY || m == PaymentMethodType.WALLET || gatewayReady(m))) any = true;
            }
            if (!any) throw new BadRequestException("payment.methods.none");
        }
        return matrix();
    }

    // ---------------------------------------------------------------- rules at placement

    /**
     * @param fromWallet what the wallet pays now (also what a top-up through Orange Money / MoMo ends up as)
     * @param onDelivery what is left to pay in cash on delivery
     */
    @Transactional(readOnly = true)
    public void assertPlaceable(PaymentOrderType t, BigDecimal fromWallet, BigDecimal onDelivery) {
        if (fromWallet != null && fromWallet.signum() > 0
                && !(enabled(PaymentMethodType.WALLET, t) || (enabled(PaymentMethodType.ORANGE_MONEY, t) && gatewayReady(PaymentMethodType.ORANGE_MONEY)))) {
            throw new BadRequestException("payment.method.disabled");
        }
        if (onDelivery != null && onDelivery.signum() > 0 && !enabled(PaymentMethodType.CASH_ON_DELIVERY, t)) {
            throw new BadRequestException("payment.cod.disabled");
        }
    }
}
